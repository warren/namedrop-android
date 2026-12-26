package io.github.warren.namedrop.poster

import io.github.warren.namedrop.plist.KeyedArchive
import io.github.warren.namedrop.plist.KeyedArchive.Boxed
import io.github.warren.namedrop.plist.KeyedArchive.array
import io.github.warren.namedrop.plist.KeyedArchive.dictionary
import io.github.warren.namedrop.plist.KeyedArchive.obj
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a Contact Poster an iPhone can read (PROTOCOL.md 4.6): one photo, no cut-out subject, the
 * name in the iPhone's default style. The reverse of [Poster].
 */
object PosterMaker {
    /** The photo's size, and the centred part of it that fills the screen, in pixels. */
    class Shape(val width: Int, val height: Int, val visibleWidth: Int, val visibleHeight: Int) {
        val x get() = (width - visibleWidth) / 2.0
        val y get() = (height - visibleHeight) / 2.0
    }

    /** The vCard lines (folded) for a poster and its Apple Watch still. */
    fun vcardLines(wallpaper: ByteArray, watchHeic: ByteArray): List<String> =
        listOf("X-WALLPAPER" to wallpaper, "X-WATCH-WALLPAPER-IMAGE-DATA" to watchHeic)
            .map { (name, data) -> ("$name:" + Base64.getEncoder().encodeToString(data)).chunked(74).joinToString("\r\n ") }

    /** The X-WALLPAPER value: [bundle] in its CNWallpaper archive. */
    fun wallpaper(bundle: Map<String, ByteArray>): ByteArray = KeyedArchive.encode(
        obj(
            "CNWallpaper",
            fields = mapOf(
                "_posterArchiveData" to Boxed(zip(bundle)), "_metadata" to null,
                "_contentIsSensitive" to false, "_sharedToMe" to false, "version" to 5,
            ),
        ),
    )

    /** The poster bundle's files. [visible] is the part that fills the screen, [whole] the whole photo. */
    fun bundle(shape: Shape, visible: ByteArray, whole: ByteArray): Map<String, ByteArray> {
        val media = UUID.randomUUID().toString().uppercase()
        val version = "configuration/versions/0"
        val contents = "$version/contents"
        val provider = "com.apple.posterkit.provider"
        return linkedMapOf(
            "manifest.plist" to manifest(),
            "configuration/$provider.identifierURL.suggestionMetadata.plist" to KeyedArchive.encode(
                obj(
                    "PRPosterSuggestionMetadata",
                    fields = mapOf(
                        "lastModifiedDate" to null, "suggestedGalleryItem" to null,
                        "suggestedComplicationsByIdentifier" to dictionary(emptyMap()),
                    ),
                ),
            ),
            "$version/$provider.instance.titleStyleConfiguration.plist" to titleStyle(),
            "$version/$provider.instance.complicationLayout.plist" to KeyedArchive.encode(
                obj(
                    "PRPosterComplicationLayout",
                    fields = listOf("sidebarComplicationIconLayout", "inlineComplication", "complications", "sidebarComplications").associateWith { null },
                ),
            ),
            "$contents/$provider.contents.otherMetadata.plist" to KeyedArchive.encode(
                obj("PRPosterMetadata", fields = mapOf("displayNameLocalizationKey" to Boxed("PHOTOS_WALLPAPER_SWITCHER_TITLE_PHOTOS"))),
            ),
            "$contents/ConfigurationModel.plist" to model(shape, media),
            "$contents/$media/style.plist" to stylePlist(),
            "$contents/$media/output.layerStack/Contents.json" to layers(shape).toByteArray(),
            "$contents/$media/output.layerStack/portrait-layer_background.HEIC" to visible,
            "$contents/$media/output.layerStack/portrait-layer_background-backfill.HEIC" to whole,
        )
    }

    fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            val folders = HashSet<String>()
            for ((path, data) in files) {
                // Apple's ZIP lists each folder before what's in it.
                path.indices.filter { path[it] == '/' }.map { path.substring(0, it + 1) }.filter(folders::add).forEach {
                    z.putNextEntry(ZipEntry(it))
                    z.closeEntry()
                }
                z.putNextEntry(ZipEntry(path))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun xml(body: String) = (
        """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
$body
</dict>
</plist>
"""
        ).toByteArray()

    private fun manifest() = xml(
        """<key>archiveVersion</key><integer>1</integer>
<key>configurationUUID</key><string>${UUID.randomUUID().toString().uppercase()}</string>
<key>extensionIdentifier</key><string>com.apple.PhotosUIPrivate.PhotosPosterProvider</string>
<key>latestConfigurationSupplement</key><integer>0</integer>
<key>latestConfigurationVersion</key><integer>0</integer>
<key>role</key><string>PRPosterRoleIncomingCall</string>""",
    )

    private fun stylePlist() = xml(
        """<key>colorSuggestions</key><array/>
<key>kind</key><string>Original</string>
<key>parameters</key>
<dict>
<key>clockColor</key><array><real>1</real><real>1</real><real>1</real></array>
<key>clockVibrancy</key><real>1</real>
<key>headroomLook</key><integer>2</integer>
</dict>""",
    )

    private fun titleStyle(): ByteArray {
        val white = KeyedArchive.Obj(
            listOf("UIColor", "NSObject"),
            mapOf("UIColorComponentCount" to 2, "UIWhite" to 1.0, "UIAlpha" to 0.5, "NSWhite" to "1 0.5".toByteArray(), "NSColorSpace" to 4),
            hints = listOf("NSColor"),
        )
        return KeyedArchive.encode(
            obj(
                "PRPosterTitleStyleConfiguration",
                fields = mapOf(
                    "preferredTitleLayout" to Boxed(0), "preferredTitleAlignment" to Boxed(0),
                    "titleColor" to obj(
                        "PRPosterColor",
                        fields = mapOf("preferredStyle" to Boxed(2), "identifier" to Boxed("vibrantMaterialColor"), "suggested" to false, "color" to white),
                    ),
                    "contentsLuminence" to Boxed(0.45), "groupName" to Boxed("PREditingLook"),
                    "timeFontConfiguration" to obj(
                        "PRPosterSystemTimeFontConfiguration", "PRPosterTimeFontConfiguration",
                        fields = mapOf("timeFontIdentifier" to Boxed("PRTimeFontIdentifierSFPro"), "isSystemItem" to true, "weight" to Boxed(510.0)),
                    ),
                    "timeNumberingSystem" to null, "alternateDateEnabled" to false, "userConfigured" to false,
                ),
            ),
        )
    }

    // Where the name goes, as shares of the visible part, from the bottom left.
    private const val TITLE_X = 0.122
    private const val TITLE_Y = 0.753
    private const val TITLE_W = 0.756
    private const val TITLE_H = 0.107

    private fun model(s: Shape, media: String): ByteArray {
        val yes = Boxed(true)
        val title = Boxed("{{$TITLE_X, $TITLE_Y}, {$TITLE_W, $TITLE_H}}")
        val visible = "{{${s.x / s.width}, ${s.y / s.height}}, {${s.visibleWidth.toDouble() / s.width}, ${s.visibleHeight.toDouble() / s.height}}}"
        return KeyedArchive.encode(
            obj(
                "PFPosterConfiguration",
                fields = mapOf(
                    "media" to array(
                        listOf(
                            obj(
                                "PFPosterMedia",
                                fields = mapOf("assetUUID" to Boxed(media), "mediaType" to 1, "subpath" to Boxed(media), "editConfiguration" to null, "version" to 0),
                            ),
                        ),
                    ),
                    "layoutConfiguration" to obj(
                        "PFWallpaperCompoundDeviceConfiguration",
                        fields = mapOf(
                            "portrait" to obj(
                                "PFParallaxLayoutConfiguration",
                                fields = mapOf(
                                    "inactiveTimeRect" to title, "timeRect" to title, "screenScale" to 3.0, "version" to 2,
                                    "screenSize" to Boxed("{${s.visibleWidth}, ${s.visibleHeight}}"), "parallaxPadding" to Boxed("{0, 0}"),
                                ),
                            ),
                            "landscape" to null,
                        ),
                    ),
                    "editConfiguration" to obj(
                        "PFPosterEditConfiguration",
                        fields = mapOf(
                            "style" to obj(
                                "PFParallaxLayerStyle",
                                fields = mapOf(
                                    "kind" to Boxed("Original"), "colorSuggestions" to array(emptyList()),
                                    "parameters" to dictionary(
                                        mapOf(
                                            "headroomLook" to Boxed(2),
                                            "clockColor" to obj("PFParallaxColor", fields = mapOf("rgbValues" to array(List(3) { Boxed(1.0) }))),
                                            "clockVibrancy" to Boxed(1.0),
                                        ),
                                    ),
                                ),
                            ),
                            "visibleFrame" to Boxed(visible), "landscapeVisibleFrame" to Boxed("{{0, 1}, {0, 0}}"),
                            "isDepthEnabled" to false, "isDepthAvailable" to false, "isLandscapeDepthEnabled" to false,
                            "isSettlingEffectEnabled" to false, "isSettlingEffectAvailable" to false,
                            "isPerspectiveZoomEnabled" to true, "version" to 2,
                        ),
                    ),
                    "identifier" to Boxed(UUID.randomUUID().toString().uppercase()),
                    "version" to 1, "options" to 32, "configurationType" to 0,
                    "userInfo" to dictionary(mapOf("assetUUID" to Boxed(media), "representsDeviceOwner" to yes, "preferPhotosSuggestionsForDeviceOwner" to yes)),
                ),
            ),
        )
    }

    private fun layers(s: Shape): String {
        fun size(w: Number, h: Number) = """{"Width": $w, "Height": $h}"""
        fun frame(x: Double, y: Double, w: Double, h: Double) = """{"Width": $w, "Height": $h, "X": $x, "Y": $y}"""
        val vw = s.visibleWidth.toDouble()
        val vh = s.visibleHeight.toDouble()
        val visible = frame(s.x, s.y, vw, vh)
        return """{
  "version": 10,
  "layers": [
    {"frame": $visible, "filename": "portrait-layer_background.HEIC", "zPosition": 0, "identifier": "background"},
    {"frame": ${frame(0.0, 0.0, s.width.toDouble(), s.height.toDouble())}, "filename": "portrait-layer_background-backfill.HEIC", "zPosition": -0.5, "identifier": "background-backfill"}
  ],
  "properties": {
    "portraitLayout": {
      "clockIntersection": 0,
      "deviceResolution": ${size(s.visibleWidth, s.visibleHeight)},
      "visibleFrame": $visible,
      "inactiveFrame": $visible,
      "timeFrame": ${frame(s.x + TITLE_X * vw, s.y + TITLE_Y * vh, TITLE_W * vw, TITLE_H * vh)},
      "clockLayerOrder": "ClockAboveBackground",
      "imageSize": ${size(s.width, s.height)},
      "parallaxPadding": ${size(0, 0)}
    },
    "settlingEffectEnabled": false,
    "depthEnabled": false,
    "clockAreaLuminance": 0.45,
    "parallaxDisabled": false
  }
}"""
    }
}

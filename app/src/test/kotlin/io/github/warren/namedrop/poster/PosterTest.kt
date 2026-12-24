package io.github.warren.namedrop.poster

import io.github.warren.namedrop.plist.BinaryPlist
import io.github.warren.namedrop.plist.BinaryPlist.PlistUid
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A made-up poster shaped like the ones iPhones send (PROTOCOL.md 4.6); no real photos. */
class PosterTest {
    @Test
    fun callingCardGoesInBeforeEndFolded() {
        val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Christie\r\nEND:VCARD\r\n"
        val jpeg = ByteArray(200) { it.toByte() }
        val out = String(CallingCard.addTo(card.toByteArray(), jpeg))
        assertTrue(out.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Christie\r\nX-CALL-BACKGROUND;ENCODING=B;TYPE=JPEG:"))
        assertTrue(out.endsWith("\r\nEND:VCARD\r\n"))
        val lines = out.split("\r\n")
        assertTrue(lines.all { it.length <= 75 })
        val value = out.substringAfter("TYPE=JPEG:").substringBefore("\r\nEND:").replace("\r\n ", "")
        assertArrayEquals(jpeg, Base64.getDecoder().decode(value))
    }

    @Test
    fun withoutPosterDropsOnlyThePosterLines() {
        val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Christie\r\nX-WALLPAPER:QUJD\r\n REVG\r\n\tR0hJ\r\n" +
            "item1.X-WATCH-WALLPAPER-IMAGE-DATA;ENCODING=b:SktM\r\n TU5P\r\nNOTE:caf\u00e9\r\nEND:VCARD\r\n"
        val stripped = Poster.withoutPoster(card.toByteArray())!!
        assertEquals("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Christie\r\nNOTE:caf\u00e9\r\nEND:VCARD\r\n", String(stripped))
        assertNull(Poster.withoutPoster(stripped))
    }

    private val dir = "configuration/versions/0/contents/0000/output.layerStack/"

    private val contentsJson = """
        {"version": 10, "layers": [
          {"frame": {"Width": 100, "Height": 200, "Y": 50, "X": 10}, "filename": "fg.HEIC", "zPosition": 50, "identifier": "foreground"},
          {"frame": {"Width": 100, "Height": 200, "Y": 50, "X": 10}, "filename": "bg.HEIC", "zPosition": 0, "identifier": "background"},
          {"frame": {"Width": 300, "Height": 400, "Y": 0, "X": 0}, "filename": "bgb.HEIC", "zPosition": -0.5, "identifier": "background-backfill"},
          {"frame": {"Width": 300, "Height": 400, "Y": 0, "X": 0}, "filename": "fgb.HEIC", "zPosition": 49.5, "identifier": "foreground-backfill"}
        ], "properties": {"portraitLayout": {
          "imageSize": {"Width": 300, "Height": 400},
          "visibleFrame": {"Width": 120, "Height": 260, "Y": 40, "X": 5},
          "timeFrame": {"Width": 90, "Height": 30, "Y": 250, "X": 20},
          "clockLayerOrder": "ClockAboveBackground"
        }, "depthEnabled": true, "note": "esc\"aped \u00e9"}}
    """.trimIndent()

    /** titleStyleConfiguration.plist: white at 0.5, "vibrant", weight 510. */
    private fun titleStyle(): ByteArray = BinaryPlist.encode(
        mapOf(
            "\$version" to 100000L,
            "\$archiver" to "NSKeyedArchiver",
            "\$top" to mapOf("root" to PlistUid(1)),
            "\$objects" to listOf(
                "\$null",
                mapOf("timeFontConfiguration" to PlistUid(2), "titleColor" to PlistUid(3)),
                mapOf("weight" to PlistUid(5)),
                mapOf("identifier" to PlistUid(6), "color" to PlistUid(4)),
                mapOf("UIWhite" to 1.0, "UIAlpha" to 0.5),
                510.0,
                "vibrantMaterialColor",
            ),
        ),
    )

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun wallpaper(zip: ByteArray): ByteArray = BinaryPlist.encode(
        mapOf(
            "\$version" to 100000L,
            "\$archiver" to "NSKeyedArchiver",
            "\$top" to mapOf("root" to PlistUid(1)),
            "\$objects" to listOf(
                "\$null",
                mapOf("_posterArchiveData" to PlistUid(2), "version" to 5L, "\$class" to PlistUid(3)),
                zip,
                mapOf("\$classname" to "CNWallpaper", "\$classes" to listOf("CNWallpaper", "NSObject")),
            ),
        ),
    )

    private fun bundle() = zip(
        mapOf(
            "manifest.plist" to ByteArray(0),
            "configuration/versions/0/com.apple.posterkit.provider.instance.titleStyleConfiguration.plist" to titleStyle(),
            dir + "Contents.json" to contentsJson.toByteArray(),
            dir + "fg.HEIC" to byteArrayOf(1),
            dir + "bg.HEIC" to byteArrayOf(2),
            dir + "bgb.HEIC" to byteArrayOf(3),
            dir + "fgb.HEIC" to byteArrayOf(4),
        ),
    )

    /** A vCard carrying the poster, folded at 75 characters as iOS does. */
    private fun vcard(): ByteArray {
        val b64 = Base64.getEncoder().encodeToString(wallpaper(bundle()))
        val folded = ("X-WALLPAPER:$b64").chunked(74).joinToString("\r\n ")
        return "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Ada\r\n$folded\r\nEND:VCARD\r\n".toByteArray()
    }

    @Test
    fun readsLayersInOrderAndFlipsToTopLeft() {
        val p = Poster.fromVCard(vcard())
        assertNotNull(p)
        p!!
        // The backfills aren't drawn; the rest bottom first.
        assertEquals(listOf("background", "foreground"), p.layers.map { it.id })
        assertArrayEquals(byteArrayOf(2), p.layers[0].heic)
        assertEquals(listOf(false, true), p.layers.map { it.inFront })
        assertEquals(300.0, p.imageWidth, 0.0)
        // Bottom-left origin in the bundle: y = 400 - 50 - 200 = 150 from the top.
        assertEquals(Poster.Rect(10.0, 150.0, 100.0, 200.0), p.layers[1].frame)
        assertEquals(Poster.Rect(5.0, 100.0, 120.0, 260.0), p.visible)
        assertEquals(Poster.Rect(20.0, 120.0, 90.0, 30.0), p.title)
        assertTrue(p.depth)
    }

    @Test
    fun readsTheNameStyle() {
        val p = Poster.fromVCard(vcard())!!
        assertEquals(510, p.titleWeight)
        // Vibrant white: drawn at 0.9 alpha rather than the stored 0.5.
        assertEquals(0xE6FFFFFF.toInt(), p.titleColor)
    }

    @Test
    fun noPosterOrBrokenPosterIsNull() {
        assertNull(Poster.fromVCard("BEGIN:VCARD\r\nFN:Ada\r\nEND:VCARD\r\n".toByteArray()))
        assertNull(Poster.fromVCard("BEGIN:VCARD\r\nX-WALLPAPER:bm90IGEgcGxpc3Q=\r\nEND:VCARD\r\n".toByteArray()))
    }

    @Test
    fun jsonHandlesEscapesAndRejectsJunk() {
        val m = Json.parse(contentsJson) as Map<*, *>
        assertEquals("esc\"aped é", (m["properties"] as Map<*, *>)["note"])
        assertTrue(runCatching { Json.parse("{\"a\": 1} x") }.isFailure)
        assertTrue(runCatching { Json.parse("[".repeat(100)) }.isFailure)
    }
}

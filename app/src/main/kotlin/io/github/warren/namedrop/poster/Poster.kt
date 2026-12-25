package io.github.warren.namedrop.poster

import io.github.warren.namedrop.plist.BinaryPlist
import io.github.warren.namedrop.plist.BinaryPlist.PlistUid
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.regex.Pattern
import java.util.zip.ZipInputStream

/**
 * A Contact Poster as an iPhone sends it: inside the vCard, as `X-WALLPAPER` (PROTOCOL.md 4.6).
 * That is a keyed archive (CNWallpaper) holding a ZIP of Apple's poster bundle: photo layers as
 * HEIC, a Contents.json that places them, and the name's style. Only what's needed to draw it
 * is kept here; decoding the HEIC images is left to the caller.
 *
 * All rectangles are in the poster photo's pixels, top-left origin (the bundle's are bottom-left).
 */
class Poster(
    /** Photo layers, bottom first. */
    val layers: List<Layer>,
    val imageWidth: Double,
    val imageHeight: Double,
    /** The part of the photo that fills the screen. */
    val visible: Rect,
    /** Where the name goes, if the poster says. */
    val title: Rect?,
    /** The name sits between the background and foreground layers (else on top of both). */
    val depth: Boolean,
    /** The name's colour, ARGB, if the poster sets one. */
    val titleColor: Int?,
    /** The name's font weight, 100-900. */
    val titleWeight: Int,
) {
    class Layer(val id: String, val z: Double, val frame: Rect, val heic: ByteArray) {
        /** Above the name when [depth] is on. */
        val inFront get() = z >= FRONT_Z
    }

    data class Rect(val x: Double, val y: Double, val w: Double, val h: Double)

    companion object {
        private const val FRONT_Z = 1.0
        private const val MAX_UNZIPPED = 64 * 1024 * 1024
        private const val MAX_ENTRIES = 512
        // Drawn: the background and the cut-out foreground. The backfills are the whole photo, for
        // when iOS shifts the layers as the phone tilts; a still poster doesn't need them.
        private val DRAWN = setOf("background", "foreground")

        /** The poster in a vCard, or null if it has none or it can't be read. */
        fun fromVCard(vcard: ByteArray): Poster? = runCatching {
            wallpaperValue(vcard)?.let { fromWallpaper(Base64.getMimeDecoder().decode(it)) }
        }.getOrNull()

        /** A line break that isn't a fold (the next line starts with a space or tab then). */
        private val PROPERTY_END = Pattern.compile("\n(?![ \t])")

        /** The properties that carry a poster: the poster itself and its Apple Watch still. */
        private val POSTER_PROPERTIES = setOf("X-WALLPAPER", "X-WATCH-WALLPAPER-IMAGE-DATA")

        /**
         * [vcard] without its poster, or null if it has none. For apps that can't show a poster
         * (Google Contacts): it's most of the card, and they take many seconds to read past it.
         */
        fun withoutPoster(vcard: ByteArray): ByteArray? {
            // Latin-1 maps every byte to one char and back, so the rest of the card stays byte for byte.
            val text = String(vcard, Charsets.ISO_8859_1)
            val out = StringBuilder(minOf(text.length, 1 shl 20))
            var dropped = false
            var start = 0
            // One search per property, however many folded lines it has: a poster has tens of thousands.
            val ends = PROPERTY_END.matcher(text)
            while (start < text.length) {
                val end = if (ends.find()) ends.end() else text.length
                val colon = text.indexOf(':', start)
                val name = if (colon in start until end) text.substring(start, colon).substringBefore(';').substringAfterLast('.').trim() else ""
                if (POSTER_PROPERTIES.any { it.equals(name, ignoreCase = true) }) dropped = true else out.append(text, start, end)
                start = end
            }
            return if (dropped) out.toString().toByteArray(Charsets.ISO_8859_1) else null
        }

        /** The X-WALLPAPER value (base64, unfolded), if any. */
        internal fun wallpaperValue(vcard: ByteArray): String? {
            val text = String(vcard, Charsets.UTF_8).replace("\r\n ", "").replace("\r\n\t", "").replace("\n ", "")
            for (line in text.lineSequence()) {
                val head = line.substringBefore(':')
                if (head == line) continue
                val name = head.substringBefore(';').substringAfterLast('.')
                if (name.equals("X-WALLPAPER", ignoreCase = true)) return line.substringAfter(':').trim()
            }
            return null
        }

        /** The poster from the decoded X-WALLPAPER (a keyed archive of CNWallpaper). */
        fun fromWallpaper(archive: ByteArray): Poster? {
            val root = BinaryPlist.decode(archive) as? Map<*, *> ?: return null
            val objects = root["\$objects"] as? List<*> ?: return null
            fun deref(v: Any?): Any? = if (v is PlistUid) objects.getOrNull(v.value.toInt()) else v
            val top = deref((root["\$top"] as? Map<*, *>)?.get("root")) as? Map<*, *> ?: return null
            val zip = deref(top["_posterArchiveData"]) as? ByteArray ?: return null
            return fromBundle(unzip(zip))
        }

        /** The poster from its bundle's files, by path. */
        internal fun fromBundle(files: Map<String, ByteArray>): Poster? {
            val contentsPath = files.keys.firstOrNull { it.endsWith("output.layerStack/Contents.json") } ?: return null
            val dir = contentsPath.removeSuffix("Contents.json")
            val contents = Json.parse(String(files.getValue(contentsPath), Charsets.UTF_8)) as? Map<*, *> ?: return null
            val props = contents["properties"] as? Map<*, *> ?: return null
            val layout = props["portraitLayout"] as? Map<*, *> ?: return null
            val size = layout["imageSize"] as? Map<*, *> ?: return null
            val w = size.num("Width") ?: return null
            val h = size.num("Height") ?: return null
            if (w <= 0 || h <= 0) return null
            fun rect(v: Any?): Rect? {
                val m = v as? Map<*, *> ?: return null
                val rw = m.num("Width") ?: return null
                val rh = m.num("Height") ?: return null
                val x = m.num("X") ?: return null
                val y = m.num("Y") ?: return null
                return Rect(x, h - y - rh, rw, rh) // bottom-left origin -> top-left
            }
            val visible = rect(layout["visibleFrame"]) ?: Rect(0.0, 0.0, w, h)
            val layers = (contents["layers"] as? List<*>).orEmpty().mapNotNull { v ->
                val m = v as? Map<*, *> ?: return@mapNotNull null
                val id = m["identifier"] as? String ?: return@mapNotNull null
                if (id !in DRAWN) return@mapNotNull null
                val file = m["filename"] as? String ?: return@mapNotNull null
                val heic = files[dir + file] ?: return@mapNotNull null
                Layer(id, m.num("zPosition") ?: 0.0, rect(m["frame"]) ?: return@mapNotNull null, heic)
            }.sortedBy { it.z }
            if (layers.isEmpty()) return null
            val style = files.entries.firstOrNull { it.key.endsWith("titleStyleConfiguration.plist") }?.value
                ?.let { runCatching { TitleStyle.read(it) }.getOrNull() }
            return Poster(
                layers = layers,
                imageWidth = w,
                imageHeight = h,
                visible = visible,
                title = rect(layout["timeFrame"]),
                depth = props["depthEnabled"] == true && layout["clockLayerOrder"] != "ClockAboveForeground",
                titleColor = style?.color,
                titleWeight = style?.weight ?: 600,
            )
        }

        private fun Map<*, *>.num(key: String) = (this[key] as? Number)?.toDouble()

        /** The bundle's files by path, with caps on count and size (the ZIP comes from another phone). */
        internal fun unzip(zip: ByteArray): Map<String, ByteArray> {
            val out = LinkedHashMap<String, ByteArray>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(zip)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (out.size >= MAX_ENTRIES) break
                    if (e.isDirectory) continue
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val n = z.read(chunk)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNZIPPED) throw IllegalArgumentException("poster bundle too big")
                        buf.write(chunk, 0, n)
                    }
                    out[e.name] = buf.toByteArray()
                }
            }
            return out
        }
    }

    /** The name's colour and weight, from titleStyleConfiguration.plist (a keyed archive). */
    internal class TitleStyle(val color: Int?, val weight: Int?) {
        companion object {
            fun read(plist: ByteArray): TitleStyle {
                val root = BinaryPlist.decode(plist) as Map<*, *>
                val objects = root["\$objects"] as List<*>
                fun deref(v: Any?): Any? = if (v is PlistUid) objects.getOrNull(v.value.toInt()) else v
                val top = deref((root["\$top"] as Map<*, *>)["root"]) as Map<*, *>
                val font = deref(top["timeFontConfiguration"]) as? Map<*, *>
                val weight = (deref(font?.get("weight")) as? Number)?.toInt()?.coerceIn(100, 900)
                val posterColor = deref(top["titleColor"]) as? Map<*, *>
                val ui = deref(posterColor?.get("color")) as? Map<*, *>
                val vibrant = (deref(posterColor?.get("identifier")) as? String)?.contains("vibrant", ignoreCase = true) == true
                return TitleStyle(ui?.let { argb(it, vibrant) }, weight)
            }

            /** UIColor's archived components to ARGB; a "vibrant" colour is drawn nearly opaque. */
            private fun argb(c: Map<*, *>, vibrant: Boolean): Int? {
                fun f(k: String) = (c[k] as? Number)?.toDouble()
                val white = f("UIWhite")
                val r = f("UIRed") ?: white ?: return null
                val g = f("UIGreen") ?: white ?: return null
                val b = f("UIBlue") ?: white ?: return null
                // iOS blends a vibrant colour with what's behind it; plain alpha would look dull.
                val a = (f("UIAlpha") ?: 1.0).let { if (vibrant) maxOf(it, 0.9) else it }
                fun byte(x: Double) = (x.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()
                return (byte(a) shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
            }
        }
    }
}

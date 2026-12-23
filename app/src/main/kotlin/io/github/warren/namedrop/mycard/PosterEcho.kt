package io.github.warren.namedrop.mycard

import io.github.warren.namedrop.airdrop.OurCard

/**
 * Debug builds: sends the iPhone's own Contact Poster back inside our card, to learn whether an
 * iPhone shows a poster that comes from an Android phone. Off unless [enabled].
 */
object PosterEcho {
    @Volatile var enabled = false
    @Volatile private var lines: List<String> = emptyList()

    private val POSTER_FIELDS = setOf("X-WALLPAPER", "X-WATCH-WALLPAPER-IMAGE-DATA")

    /** Keeps the poster lines (still folded) from a card the iPhone sent. */
    fun remember(vcard: ByteArray) {
        if (!enabled) return
        val out = ArrayList<String>()
        var keep = false
        for (raw in String(vcard, Charsets.UTF_8).split("\r\n", "\n")) {
            if (raw.startsWith(" ") || raw.startsWith("\t")) {
                if (keep) out += raw
                continue
            }
            val name = raw.substringBefore(':').substringBefore(';').substringAfterLast('.').uppercase()
            keep = name in POSTER_FIELDS
            if (keep) out += raw
        }
        lines = out
    }

    /** [card] with the remembered poster added before END:VCARD. */
    fun apply(card: OurCard?): OurCard? {
        if (!enabled || card == null || lines.isEmpty()) return card
        val own = String(card.vcard, Charsets.UTF_8).split("\r\n", "\n")
            .filter { it.isNotEmpty() && !it.startsWith("END:VCARD", ignoreCase = true) }
        val vcard = (own + lines + "END:VCARD").joinToString("\r\n", postfix = "\r\n").toByteArray(Charsets.UTF_8)
        return OurCard(card.fullName, card.handle, vcard)
    }
}

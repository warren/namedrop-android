package io.github.warren.namedrop.airdrop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class ReceivedCardsTest {
    @Test
    fun keepsOnlyTheNewestTwenty() {
        val dir = Files.createTempDirectory("cards").toFile()
        try {
            // 25 cards, oldest first, a second apart.
            val files = (1..25).map { i ->
                java.io.File(dir, "${1_000L * i}-Card $i.vcf").apply {
                    writeText("BEGIN:VCARD\nEND:VCARD\n")
                    setLastModified(1_700_000_000_000L + 1_000L * i)
                }
            }
            ReceivedCards.prune(dir)
            val left = dir.listFiles().orEmpty().map { it.name }.toSet()
            assertEquals(ReceivedCards.KEEP, left.size)
            assertEquals(files.takeLast(20).map { it.name }.toSet(), left)
        } finally {
            dir.deleteRecursively()
        }
    }
}

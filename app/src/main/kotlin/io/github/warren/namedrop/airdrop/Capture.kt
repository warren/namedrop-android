package io.github.warren.namedrop.airdrop

import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug builds only: keeps every request the iPhone makes (and our answer) as files, to study
 * payloads we don't handle yet (the Contact Poster). Off unless [dir] is set.
 */
object Capture {
    @Volatile var dir: File? = null
    private val seq = AtomicInteger()

    fun save(server: String, method: String, path: String, headers: String, body: ByteArray, status: Int, reply: ByteArray) {
        val d = dir ?: return
        try {
            d.mkdirs()
            val name = "%03d-%s-%s".format(seq.incrementAndGet(), server, path.trim('/').replace(Regex("[^A-Za-z0-9]"), "_").ifEmpty { "root" })
            File(d, "$name.txt").writeText("$method $path -> $status\n$headers\nrequest ${body.size} B, reply ${reply.size} B\n")
            File(d, "$name-req.bin").writeBytes(body)
            File(d, "$name-reply.bin").writeBytes(reply)
        } catch (_: Exception) {
            // Research aid only: never let it get in the way of a swap.
        }
    }
}

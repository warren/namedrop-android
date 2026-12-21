package io.github.warren.namedrop.airdrop

import io.github.warren.namedrop.plist.BinaryPlist
import java.util.Locale
import java.util.UUID

/** A contact card the iPhone sent in /Exchange. */
class ReceivedCard(val transferId: String?, val fullName: String?, val handle: Map<*, *>?, val vcard: ByteArray)

/** Our answer to /Exchange: our card, or null for Receive Only. */
class OurCard(val fullName: String, val handle: Map<String, Any>, val vcard: ByteArray)

/**
 * AirDrop's request bodies and responses (PROTOCOL.md 4.3), independent of the HTTP stack.
 * All bodies are binary plists. Each handler takes the request body and returns the response body.
 */
class AirDropHandlers(
    private val listener: UUID,
    private val computerName: String,
    private val modelName: String,
) {
    class BadRequest(message: String) : Exception(message)

    private fun parse(body: ByteArray): Map<*, *> = parsePlist(body)

    /** /Hello: answer with our listener UUID, echoing the feature flags and context. */
    fun hello(body: ByteArray): ByteArray {
        val req = parse(body)
        return BinaryPlist.encode(
            linkedMapOf(
                "id" to linkedMapOf("id" to listener.toString().uppercase(Locale.US)),
                "featureFlags" to (req["featureFlags"] as? Long ?: 3L),
                "contextType" to (req["contextType"] ?: linkedMapOf("unknown" to emptyMap<String, Any>())),
            ),
        )
    }

    /** /Ask: accept right away. Returns the transfer id (for logs) and the response. */
    fun ask(body: ByteArray): Pair<String?, ByteArray> {
        val req = parse(body)
        val response = BinaryPlist.encode(linkedMapOf("ReceiverModelName" to modelName, "ReceiverComputerName" to computerName))
        return transferId(req) to response
    }

    /** Reads the iPhone's card from an /Exchange request; null if it chose Receive Only. */
    fun exchangeRequest(body: ByteArray): Pair<String?, ReceivedCard?> = parseExchangeBody(body)


    /** /Discover on the classic AirDrop service (HTTPS/1.1, port 8770). */
    fun discover(): ByteArray = BinaryPlist.encode(
        linkedMapOf(
            "ReceiverMediaCapabilities" to """{"Version": 1}""".toByteArray(),
            "ReceiverComputerName" to computerName,
            "ReceiverModelName" to modelName,
            "IsAirDropable" to true,
            "DeviceSupportFlags" to 0x1B3FBL,
        ),
    )


    companion object {
        private fun parsePlist(body: ByteArray): Map<*, *> =
            runCatching { BinaryPlist.decode(body) as Map<*, *> }.getOrElse { throw BadRequest("body isn't a plist dictionary: $it") }

        private fun transferId(req: Map<*, *>): String? = when (val t = req["TransferID"]) {
            is Map<*, *> -> t["id"] as? String
            is String -> t
            else -> null
        }

        /** An /Exchange body (request or response, same shape): the transfer id and the card, if any. */
        fun parseExchangeBody(body: ByteArray): Pair<String?, ReceivedCard?> {
            val req = parsePlist(body)
            val id = transferId(req)
            val vcard = req["VCardData"] as? ByteArray ?: return id to null
            return id to ReceivedCard(id, req["FullName"] as? String, req["Handle"] as? Map<*, *>, vcard)
        }

        /**
         * The structure of a request body without its values, for the log: keys, types and sizes.
         * Data that is itself a binary plist is opened; vCard data lists its property names.
         */
        fun shape(body: ByteArray): String = runCatching { shapeOf(BinaryPlist.decode(body), 0) }.getOrElse { "not a plist (${body.size} B)" }

        private fun shapeOf(v: Any?, depth: Int): String = when {
            depth > 6 -> "…"
            v is Map<*, *> -> v.entries.joinToString(", ", "{", "}") { (k, x) -> "$k: ${shapeOf(x, depth + 1)}" }
            v is List<*> -> if (v.isEmpty()) "[]" else "[${v.size} × ${shapeOf(v[0], depth + 1)}]"
            v is ByteArray && v.size >= 8 && String(v, 0, 8, Charsets.US_ASCII) == "bplist00" ->
                "bplist(${v.size} B) " + runCatching { shapeOf(BinaryPlist.decode(v), depth + 1) }.getOrDefault("?")
            v is ByteArray && String(v, 0, minOf(v.size, 11), Charsets.US_ASCII).equals("BEGIN:VCARD", ignoreCase = true) ->
                "vcard(${v.size} B: ${vcardProperties(v)})"
            v is ByteArray -> "data(${v.size} B)"
            v is String -> "str(${v.length})"
            v is Boolean -> "bool"
            v is Number -> "num"
            else -> v?.javaClass?.simpleName ?: "null"
        }

        /** Property names in a vCard, with counts: "N, FN, TEL×2, PHOTO(41230 B)". */
        private fun vcardProperties(vcard: ByteArray): String {
            val lines = String(vcard, Charsets.UTF_8).replace("\r\n ", "").replace("\n ", "").lines()
            val counts = LinkedHashMap<String, Int>()
            val sizes = HashMap<String, Int>()
            for (line in lines) {
                val head = line.substringBefore(':')
                if (head.isEmpty() || head == line) continue
                val name = head.substringBefore(';').substringAfterLast('.').uppercase()
                if (name == "BEGIN" || name == "END") continue
                counts[name] = (counts[name] ?: 0) + 1
                sizes[name] = (sizes[name] ?: 0) + line.length
            }
            return counts.entries.joinToString(", ") { (n, c) ->
                val size = if ((sizes[n] ?: 0) > 200) "(${sizes[n]} B)" else ""
                if (c > 1) "$n×$c$size" else "$n$size"
            }
        }

        /** The card in an /Exchange response (reader role), or null for Receive Only. */
        fun parseExchange(body: ByteArray): ReceivedCard? = parseExchangeBody(body).second

        /** The /Exchange response: the transfer id, plus our card unless [ours] is null (Receive Only). */
        fun exchangeResponse(transferId: String?, ours: OurCard?): ByteArray {
            val map = linkedMapOf<String, Any>("TransferID" to linkedMapOf("id" to (transferId ?: "")))
            if (ours != null) {
                map["FullName"] = ours.fullName
                map["Handle"] = ours.handle
                map["VCardData"] = ours.vcard
            }
            return BinaryPlist.encode(map)
        }

        // --- Client side (reader role): the requests an iPhone sends when it's the client ---

        fun helloRequest(transferId: String): ByteArray = BinaryPlist.encode(
            linkedMapOf(
                "id" to linkedMapOf("id" to transferId),
                "featureFlags" to 3L,
                "contextType" to linkedMapOf("unknown" to emptyMap<String, Any>()),
            ),
        )

        fun askRequest(transferId: String, sender: UUID, computerName: String, modelName: String): ByteArray = BinaryPlist.encode(
            linkedMapOf(
                "TransferID" to linkedMapOf("id" to transferId),
                "TransferType" to linkedMapOf("exchange" to linkedMapOf("type" to "vcf")),
                "SenderID" to sender.toString().uppercase(Locale.US),
                "SenderComputerName" to computerName,
                "SenderModelName" to modelName,
                "Items" to emptyList<Any>(),
                "Files" to emptyList<Any>(),
                "ConvertMediaFormats" to false,
            ),
        )

        /** The /Exchange request has the response's shape: our card, or the transfer id alone. */
        fun exchangeRequestBody(transferId: String, ours: OurCard?) = exchangeResponse(transferId, ours)

        /** `{ phone: { _0: digits } }` or `{ email: { _0: address } }`. Without one, iOS drops our card. */
        fun phoneHandle(digits: String) = linkedMapOf("phone" to linkedMapOf("_0" to digits))
        fun emailHandle(address: String) = linkedMapOf("email" to linkedMapOf("_0" to address))
    }
}

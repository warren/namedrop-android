package io.github.warren.namedrop.plist

import io.github.warren.namedrop.plist.BinaryPlist.PlistUid

/**
 * Writes Apple's NSKeyedArchiver format: a binary plist whose "$objects" list holds every object
 * once, with references between them.
 *
 * In an object's fields a [Boxed] value, another [Obj] or null becomes a reference, as an archived
 * NSString, NSNumber or nil does; anything else (a plain Int, Double or Boolean) is written in place.
 */
object KeyedArchive {
    class Obj(val classes: List<String>, val fields: Map<String, Any?>, val hints: List<String> = emptyList())

    class Boxed(val value: Any)

    fun obj(vararg classes: String, fields: Map<String, Any?>) = Obj(classes.toList() + "NSObject", fields)

    fun array(items: List<Any?>) = obj("NSArray", fields = mapOf("NS.objects" to items))

    fun dictionary(entries: Map<String, Any?>) =
        obj("NSDictionary", fields = mapOf("NS.keys" to entries.keys.toList(), "NS.objects" to entries.values.toList()))

    fun encode(root: Obj): ByteArray {
        val objects = ArrayList<Any?>()
        objects += "\$null"
        val classes = HashMap<List<String>, PlistUid>()

        fun add(v: Any?): PlistUid {
            if (v == null) return PlistUid(0)
            val uid = PlistUid(objects.size.toLong())
            objects += null
            objects[uid.value.toInt()] = when (v) {
                is Boxed -> v.value
                is Obj -> {
                    val out = LinkedHashMap<String, Any?>()
                    for ((k, f) in v.fields) {
                        out[k] = when (f) {
                            null, is Boxed, is Obj -> add(f)
                            is List<*> -> f.map(::add)
                            else -> f
                        }
                    }
                    out["\$class"] = classes[v.classes] ?: PlistUid(objects.size.toLong()).also {
                        classes[v.classes] = it
                        objects += buildMap {
                            put("\$classname", v.classes.first())
                            put("\$classes", v.classes)
                            if (v.hints.isNotEmpty()) put("\$classhints", v.hints)
                        }
                    }
                    out
                }
                else -> v
            }
            return uid
        }

        val top = add(root)
        return BinaryPlist.encode(
            linkedMapOf("\$version" to 100_000, "\$archiver" to "NSKeyedArchiver", "\$top" to mapOf("root" to top), "\$objects" to objects),
        )
    }
}

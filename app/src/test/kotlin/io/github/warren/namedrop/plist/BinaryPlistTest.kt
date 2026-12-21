package io.github.warren.namedrop.plist

import io.github.warren.namedrop.snap.Snap.hex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class BinaryPlistTest {

    /** Made by Python's plistlib (FMT_BINARY), which follows Apple's format. */
    private val pythonFixture = hex(
        "62706C6973743030DB0102030405060708090A0B0C0F1015161718191A1B1C5A5472616E7366657249445846756C6C4E616D65" +
            "5648616E646C6559564361726444617461554974656D735F1013436F6E766572744D65646961466F726D6174735C666561747572" +
            "65466C61677353626967536E6567527069546C6F6E67D10D0E5269645F102430413142324333442D344535462D363037312D3832" +
            "39332D4134423543364437453846396B005A006F00EB0020004500780061006D0070006C0065D111125570686F6E65D11314525F" +
            "305B31353535313233343536374F1025424547494E3A56434152440D0A56455253494F4E3A332E300D0A454E443A56434152440D" +
            "0AA008100313000000010000000013FFFFFFFFFFFFFFFB23400C0000000000005F10147878787878787878787878787878787878" +
            "7878780008001F002A0033003A0044004A0060006D007100750078007D0080008300AA00C100C400CA00CD00D000DC0104010501" +
            "0601080111011A01230000000000000201000000000000001D0000000000000000000000000000013A",
    )

    private val sample: Map<String, Any?> = linkedMapOf(
        "TransferID" to linkedMapOf("id" to "0A1B2C3D-4E5F-6071-8293-A4B5C6D7E8F9"),
        "FullName" to "Zoë Example",
        "Handle" to linkedMapOf("phone" to linkedMapOf("_0" to "15551234567")),
        "VCardData" to "BEGIN:VCARD\r\nVERSION:3.0\r\nEND:VCARD\r\n".toByteArray(),
        "Items" to emptyList<Any>(),
        "ConvertMediaFormats" to false,
        "featureFlags" to 3L,
        "big" to 4294967296L,
        "neg" to -5L,
        "pi" to 3.5,
        "long" to "x".repeat(20),
    )

    private fun assertPlistEquals(expected: Any?, actual: Any?) {
        when (expected) {
            is ByteArray -> assertArrayEquals(expected, actual as ByteArray)
            is Map<*, *> -> {
                actual as Map<*, *>
                assertEquals(expected.keys.toList(), actual.keys.toList())
                expected.forEach { (k, v) -> assertPlistEquals(v, actual[k]) }
            }
            is List<*> -> {
                actual as List<*>
                assertEquals(expected.size, actual.size)
                expected.indices.forEach { assertPlistEquals(expected[it], actual[it]) }
            }
            else -> assertEquals(expected, actual)
        }
    }

    @Test
    fun decodesPythonOutput() {
        assertPlistEquals(sample, BinaryPlist.decode(pythonFixture))
    }

    @Test
    fun roundTrips() {
        assertPlistEquals(sample, BinaryPlist.decode(BinaryPlist.encode(sample)))
    }

    @Test
    fun handlesLargeData() {
        val photo = ByteArray(60_000) { it.toByte() }
        val decoded = BinaryPlist.decode(BinaryPlist.encode(mapOf("VCardData" to photo))) as Map<*, *>
        assertArrayEquals(photo, decoded["VCardData"] as ByteArray)
    }

    @Test
    fun writesFileForExternalCheck() {
        // Lets a developer confirm interop with: python3 -c "import plistlib;print(plistlib.load(open(F,'rb')))"
        File(System.getProperty("java.io.tmpdir"), "namedrop-plist-check.bin").writeBytes(BinaryPlist.encode(sample))
    }

    @Test(expected = BinaryPlist.PlistException::class)
    fun rejectsGarbage() {
        BinaryPlist.decode("bplist00".toByteArray() + ByteArray(40) { 0x7F })
    }

    @Test(expected = BinaryPlist.PlistException::class)
    fun rejectsSelfReference() {
        // An array whose only element is itself: must hit the depth cap, not overflow the stack.
        BinaryPlist.decode(
            hex("6270" + "6C69737430" + "30" + "A1" + "00" + "08") +
                hex("000000000000" + "01" + "01" + "0000000000000001" + "0000000000000000" + "000000000000000A"),
        )
    }
}

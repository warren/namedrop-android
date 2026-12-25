package io.github.warren.namedrop.mycard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class PhoneFormatTest {
    private val android = PhoneFormat.byCountry
    private val sim = PhoneFormat.simCountry
    private val locale = Locale.getDefault()

    /** Stands in for Android's formatter, which doesn't run here. */
    @Before fun fakeAndroid() {
        PhoneFormat.byCountry = { digits, region ->
            when {
                digits == "+44" -> "+44 " // Android's ends in a space here too
                digits == "+442079460958" -> "+44 20 7946 0958"
                digits == "0612345678" && region == "FR" -> "06 12 34 56 78"
                else -> digits
            }
        }
    }

    @After fun restore() {
        PhoneFormat.byCountry = android
        PhoneFormat.simCountry = sim
        Locale.setDefault(locale)
    }

    @Test fun theSimsCountryComesBeforeTheLanguage() {
        Locale.setDefault(Locale.US)
        PhoneFormat.simCountry = { "fr" }
        assertEquals("FR", PhoneFormat.region())
        assertEquals("06 12 34 56 78", PhoneFormat.display("0612345678"))
        PhoneFormat.simCountry = { "" }
        assertEquals("US", PhoneFormat.region())
        assertEquals("(234) 567-8901", PhoneFormat.display("2345678901"))
    }

    @Test fun formatsAsTheDigitsComeIn() {
        // A leading 1 is the country code (no US number starts with 1), so these start at 2.
        val typed = "2345678901"
        val shown = (1..typed.length).map { PhoneFormat.display(typed.take(it), "US") }
        assertEquals(
            listOf("2", "23", "234", "234-5", "234-56", "234-567", "234-5678", "(234) 567-89", "(234) 567-890", "(234) 567-8901"),
            shown,
        )
    }

    @Test fun countryCodeOne() {
        assertEquals("1 (234) 567-8901", PhoneFormat.display("12345678901", "US"))
        assertEquals("1 (23", PhoneFormat.display("123", "US"))
        assertEquals("+1 (234)", PhoneFormat.display("+1234", "US"))
        for (region in listOf("US", "FR", "")) assertEquals("+1 (234) 567-8901", PhoneFormat.display("+12345678901", region))
    }

    @Test fun alreadyFormattedNumbersComeOutTheSame() {
        assertEquals("(555) 010-2030", PhoneFormat.display("555.010.2030", "US"))
        assertEquals("+1 (555) 010-2030", PhoneFormat.display("+1 (555) 010-2030", "US"))
        assertEquals("+15550102030", PhoneFormat.editable("+1 (555) 010-2030", "US"))
    }

    @Test fun aCountryCodeFormatsInAnyRegion() {
        for (region in listOf("US", "GB", "FR", "")) {
            assertEquals("+44 20 7946 0958", PhoneFormat.display("+442079460958", region))
            assertEquals("+442079460958", PhoneFormat.editable("+44 20 7946 0958", region))
        }
    }

    @Test fun numbersWithoutACountryCodeFollowTheRegion() {
        assertEquals("06 12 34 56 78", PhoneFormat.display("0612345678", "FR"))
        assertEquals("0612345678", PhoneFormat.editable("06.12.34.56.78", "FR"))
        // On a US phone it's no US number, so it stays as typed.
        assertEquals("06 12 34 56 78", PhoneFormat.display("06 12 34 56 78", "US"))
        assertEquals("06 12 34 56 78", PhoneFormat.editable("06 12 34 56 78", "US"))
        assertEquals("020 7946 0958", PhoneFormat.editable("020 7946 0958", "US"))
    }

    @Test fun aSpaceAfterTheCountryCodeStays() {
        assertEquals("+44 ", PhoneFormat.editable("+44 ", "US"))
        assertEquals("+44", PhoneFormat.display("+44", "US"))
    }

    @Test fun numbersThatDontFitAreLeftAlone() {
        for (n in listOf("123456789012", "+44 (0)20 7946 0958", "1-800-FLOWERS", "(555) 010-2030,42", "*#06#", "+999 12 34")) {
            assertEquals(n, PhoneFormat.display(n, "US"))
            assertEquals(n, PhoneFormat.editable(n, "US"))
        }
    }
}

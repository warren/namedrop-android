package io.github.warren.namedrop.mycard

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneFormatTest {
    @Test fun formatsAsTheDigitsComeIn() {
        // A leading 1 is the country code (no US number starts with 1), so these start at 2.
        val typed = "2345678901"
        val shown = (1..typed.length).map { PhoneFormat.format(typed.take(it)) }
        assertEquals(
            listOf("2", "23", "234", "234-5", "234-56", "234-567", "234-5678", "(234) 567-89", "(234) 567-890", "(234) 567-8901"),
            shown,
        )
    }

    @Test fun countryCodeOne() {
        assertEquals("1 (234) 567-8901", PhoneFormat.format("12345678901"))
        assertEquals("+1 (234) 567-8901", PhoneFormat.format("+12345678901"))
        assertEquals("1 (23", PhoneFormat.format("123"))
        assertEquals("+1 (234)", PhoneFormat.format("+1234"))
    }

    @Test fun numbersThatDontFitAreLeftAlone() {
        assertEquals("+44 20 7946 0958", PhoneFormat.format("+44 20 7946 0958"))
        assertEquals("123456789012", PhoneFormat.format("123456789012"))
        assertEquals("+44 20 7946 0958", PhoneFormat.display("+44 20 7946 0958", "US"))
    }

    @Test fun alreadyFormattedNumbersComeOutTheSame() {
        assertEquals("(555) 010-2030", PhoneFormat.display("555.010.2030", "US"))
        assertEquals("+1 (555) 010-2030", PhoneFormat.display("+1 (555) 010-2030", "US"))
        assertEquals("+15550102030", PhoneFormat.editable("+1 (555) 010-2030", "US"))
    }

    @Test fun otherRegionsKeepNumbersAsTyped() {
        assertEquals("555 010 2030", PhoneFormat.display("555 010 2030", "GB"))
        assertEquals("555 010 2030", PhoneFormat.editable("555 010 2030", "GB"))
    }
}

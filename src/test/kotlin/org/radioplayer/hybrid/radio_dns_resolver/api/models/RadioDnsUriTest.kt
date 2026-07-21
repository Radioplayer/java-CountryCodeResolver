package org.radioplayer.hybrid.radio_dns_resolver.api.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Tests for the ETSI TS 103 270 bearer URI value objects: rendering, validation and parsing.
 *
 * The rendering expectations are taken verbatim from the normative examples in table 4 (FM,
 * clause 5.1.1.4) and table 8 (DAB, clause 5.1.2.4).
 */
class RadioDnsUriTest {

    // --- Normative examples --------------------------------------------------------------------

    @Test
    fun `renders every FM example of table 4`() {
        assertEquals("fm:ce1.c586.09580", RadioDnsUri.Fm("ce1", "c586", "09580").uriString)
        assertEquals("fm:de0.d1e0.10390", RadioDnsUri.Fm("de0", "d1e0", "10390").uriString)
        assertEquals("fm:ce1.c201.*", RadioDnsUri.Fm("ce1", "c201", "*").uriString)
    }

    @Test
    fun `renders every DAB example of table 8`() {
        assertEquals("dab:de0.100c.d220.0", RadioDnsUri.Dab("de0", "100c", "d220", "0").uriString)
        assertEquals("dab:ce1.c18c.cc86.0", RadioDnsUri.Dab("ce1", "c18c", "cc86", "0").uriString)
        assertEquals(
            "dab:ce1.c185.e1c00098.0.004",
            RadioDnsUri.Dab("ce1", "c185", "e1c00098", "0", uatype = "004").uriString,
        )
    }

    @Test
    fun `parses every normative example back to an equal object`() {
        val examples = listOf(
            RadioDnsUri.Fm("ce1", "c586", "09580"),
            RadioDnsUri.Fm("de0", "d1e0", "10390"),
            RadioDnsUri.Fm("ce1", "c201", "*"),
            RadioDnsUri.Dab("de0", "100c", "d220", "0"),
            RadioDnsUri.Dab("ce1", "c18c", "cc86", "0"),
            RadioDnsUri.Dab("ce1", "c185", "e1c00098", "0", uatype = "004"),
        )

        for (example in examples) {
            assertEquals(example, RadioDnsUri.parse(example.uriString))
        }
    }

    // --- FM ------------------------------------------------------------------------------------

    @Test
    fun `Fm accepts the any-frequency wildcard`() {
        // Clause 5.1.1.4: the frequency may be "*", meaning the device locates the source from the
        // PI code alone.
        val uri = RadioDnsUri.Fm(gcc = "ce1", pi = "c201", frequency = RadioDnsUri.ANY_FREQUENCY)

        assertEquals("fm:ce1.c201.*", uri.uriString)
        assertEquals(uri, RadioDnsUri.parse("fm:ce1.c201.*"))
    }

    @Test
    fun `Fm rejects malformed components`() {
        // Upper case is rejected on purpose: the ETSI form is normalised to lower case, and callers
        // are expected to hand over an already-normalised GCC.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("DE0", "4479", "09580") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de00", "4479", "09580") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de0", "447", "09580") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de0", "447g", "09580") }
        // 95,8 MHz is "09580": always 5 characters, with a leading zero below 100 MHz.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de0", "4479", "9580") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de0", "4479", "0958a") }
        // The wildcard stands for the whole field; it is not a prefix or a partial match.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Fm("de0", "4479", "0958*") }
    }

    // --- DAB -----------------------------------------------------------------------------------

    @Test
    fun `Dab treats the UAtype as optional`() {
        assertNull(RadioDnsUri.Dab("ce1", "c185", "c221", "0").uatype)
        assertEquals("004", RadioDnsUri.Dab("ce1", "c185", "c221", "0", uatype = "004").uatype)
    }

    @Test
    fun `Dab accepts an eight character SID`() {
        assertEquals("dab:ce1.c185.e1c00098.0", RadioDnsUri.Dab("ce1", "c185", "e1c00098", "0").uriString)
    }

    @Test
    fun `Dab rejects malformed components`() {
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce11", "c185", "c221", "0") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c18", "c221", "0") }
        // A SId is either 4 or 8 characters, never anything in between.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c22100", "0") }
        // Table 5: the SCIdS is a single hexadecimal character. Three characters is the width of the
        // UAtype, which is a separate trailing component.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "abc") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "ab") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "") }
        // The UAtype, when present, is exactly 3 hexadecimal characters.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "0", uatype = "04") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "0", uatype = "0044") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.Dab("ce1", "c185", "c221", "0", uatype = "00g") }
    }

    // --- Parsing -------------------------------------------------------------------------------

    @Test
    fun `parse round trips a DAB URI carrying a UAtype`() {
        val parsed = RadioDnsUri.parse("dab:ce1.c185.e1c00098.0.004")

        assertEquals(RadioDnsUri.Dab("ce1", "c185", "e1c00098", "0", uatype = "004"), parsed)
        assertEquals("004", (parsed as RadioDnsUri.Dab).uatype)
    }

    @Test
    fun `parse normalises case and surrounding whitespace`() {
        assertEquals(
            RadioDnsUri.Fm("de0", "4479", "09580"),
            RadioDnsUri.parse("  FM:DE0.4479.09580  "),
        )
    }

    @Test
    fun `parse rejects an unknown scheme`() {
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("http:de0.4479.09580") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("de0.4479.09580") }
        // Bearers the standard defines but this library does not model yet.
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("drm:e1c238") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("hd:292.07a26") }
    }

    @Test
    fun `parse rejects a wrong number of components`() {
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("fm:de0.4479") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("fm:de0.4479.09580.0") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("dab:ce1.c185.c221") }
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("dab:ce1.c185.c221.0.004.9") }
    }

    @Test
    fun `parse rejects components that are individually malformed`() {
        assertThrows(IllegalArgumentException::class.java) { RadioDnsUri.parse("fm:de0.4479.958") }
    }
}

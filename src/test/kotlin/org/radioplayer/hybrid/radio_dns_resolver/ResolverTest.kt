package org.radioplayer.hybrid.radio_dns_resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the original Java resolver, which the Kotlin facade delegates to.
 *
 * These cover the contract the facade deliberately hides: the exceptions, the mutually exclusive
 * setters and the multi-candidate result list.
 */
class ResolverTest {

    // --- Dataset -------------------------------------------------------------------------------

    @Test
    fun `ensureLoaded reports the bundled dataset`() {
        assertTrue("countries.csv should be on the classpath", Resolver.ensureLoaded() > 200)
    }

    @Test
    fun `every row of the bundled CSV is loaded`() {
        // Exact on purpose. Countries with no bordering countries leave the last CSV column empty,
        // and String.split(",") drops trailing empty fields, which used to discard five rows
        // (Bermuda, Hong Kong, Macau, New Zealand, Saint Helena) without any error.
        assertEquals(231, Resolver.ensureLoaded())
    }

    @Test
    fun `countries with no bordering countries still resolve`() {
        // The five rows with an empty adjacency column, resolved through their own country id.
        assertEquals("ca2", gccByIso("BM", pi = "C123")) // Bermuda
        assertEquals("ff1", gccByIso("HK", pi = "F123")) // Hong Kong
        assertEquals("6f2", gccByIso("MO", pi = "6123")) // Macau
        assertEquals("9f1", gccByIso("NZ", pi = "9123")) // New Zealand
        assertEquals("ad1", gccByIso("SH", pi = "A123")) // Saint Helena
    }

    @Test
    fun `countries with no bordering countries are also reachable by ECC`() {
        val resolver = Resolver()
        resolver.setDabSId("C123")
        resolver.setExtendedCountryCode("A2")

        assertEquals("ca2", resolver.resolveGCC().single().gcc)
    }

    // --- Annex A.1: deriving the GCC from a received ECC -----------------------------------------

    @Test
    fun `resolves the three normative examples of clause A1`() {
        // EXAMPLE 1: RDS PI code = C479, ECC = E1 -> GCC = C + E1 = CE1
        val fm = Resolver()
        fm.setRdsPiCode("C479")
        fm.setExtendedCountryCode("E1")
        assertEquals("ce1", fm.resolveGCC().single().gcc)

        // EXAMPLE 2: DAB SId = D310, ECC = E0 -> GCC = D + E0 = DE0
        val dab = Resolver()
        dab.setDabSId("D310")
        dab.setExtendedCountryCode("E0")
        assertEquals("de0", dab.resolveGCC().single().gcc)

        // EXAMPLE 3: DAB SId = E1F59B37 -> GCC = F + E1 = FE1
        // A 32-bit SId carries the ECC in its first two nibbles and the country code in the third.
        val dataService = Resolver()
        dataService.setDabSId("E1F59B37")
        assertEquals("fe1", dataService.resolveGCC().single().gcc)
    }

    // --- Annex A.2: country ids shared by two countries -------------------------------------------

    @Test
    fun `disambiguates the US and Canada on their shared country code B`() {
        // Annex A.2, NOTE: RDS country code 'B' is shared. PI codes beginning B1 and B8 to BF are
        // allocated to the United States, B2 to B7 to Canada, so the second nibble decides which
        // ECC applies -- and therefore whether the GCC is ba0 (US, ECC A0) or ba1 (Canada, ECC A1).
        assertEquals("ba0", gccByIso("US", pi = "B101"))
        assertEquals("ba0", gccByIso("US", pi = "BF01"))
        assertEquals("ba1", gccByIso("CA", pi = "B301"))
        assertEquals("ba1", gccByIso("CA", pi = "B701"))
    }

    @Test
    fun `resolves a shared country code across the US-Canada border`() {
        // A receiver in one country picking up a station allocated to the other.
        assertEquals("ba1", gccByIso("US", pi = "B201")) // Canadian allocation, device in the US
        assertEquals("ba0", gccByIso("CA", pi = "B901")) // US allocation, device in Canada
    }

    @Test
    fun `a two-nibble match still yields a three character GCC`() {
        // Clause A.1: a GCC is always the 1-char country code plus the 2-char ECC. The two-nibble
        // form only selects the right country row; it never leaks into the GCC itself.
        val result = Resolver().apply { setIsoCountryCode("US"); setRdsPiCode("B101") }.resolveGCC().single()

        assertEquals("B", result.broadcastCountryCode)
        assertEquals("A0", result.ecc)
        assertEquals("US", result.isoCountryCode)
        assertEquals(3, result.gcc.length)
    }

    @Test
    fun `the two-nibble rule does not apply to DAB`() {
        // Figure A.1 defines CC2 as the second nibble of the RDS/RBDS PI code only. A DAB SId of
        // C221 in the UK must still match on 'C' alone.
        val resolver = Resolver()
        resolver.setIsoCountryCode("GB")
        resolver.setDabSId("C221")

        assertEquals("ce1", resolver.resolveGCC().single().gcc)
    }

    private fun gccByIso(isoCountryCode: String, pi: String): String =
        Resolver().apply { setIsoCountryCode(isoCountryCode); setRdsPiCode(pi) }.resolveGCC().single().gcc

    // --- Setter validation ---------------------------------------------------------------------

    @Test
    fun `setters reject malformed input`() {
        val resolver = Resolver()

        assertThrows(IllegalArgumentException::class.java) { resolver.setIsoCountryCode("GBR") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setIsoCountryCode("G1") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setIsoCountryCode(null) }
        assertThrows(IllegalArgumentException::class.java) { resolver.setExtendedCountryCode("ZZ") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setRdsPiCode("12g4") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setRdsPiCode("123") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setDabSId("12345") }
        assertThrows(IllegalArgumentException::class.java) { resolver.setDabSId(null) }
    }

    @Test
    fun `input is case insensitive`() {
        val lower = Resolver().apply { setIsoCountryCode("gb"); setDabSId("c221") }.resolveGCC().single()
        val upper = Resolver().apply { setIsoCountryCode("GB"); setDabSId("C221") }.resolveGCC().single()

        assertEquals("ce1", lower.gcc)
        assertEquals(lower, upper)
    }

    // --- Mutually exclusive inputs ---------------------------------------------------------------

    @Test
    fun `setExtendedCountryCode supersedes a previously set country code`() {
        val resolver = Resolver()
        resolver.setIsoCountryCode("GB")      // on its own this would resolve to ce1
        resolver.setExtendedCountryCode("E0") // 'C' + E0 is Malta
        resolver.setDabSId("c221")

        assertEquals("ce0", resolver.resolveGCC().single().gcc)
    }

    @Test
    fun `setIsoCountryCode supersedes a previously set ECC`() {
        val resolver = Resolver()
        resolver.setExtendedCountryCode("E0")
        resolver.setIsoCountryCode("GB")
        resolver.setDabSId("c221")

        assertEquals("ce1", resolver.resolveGCC().single().gcc)
    }

    @Test
    fun `an eight character SID supplies its own ECC`() {
        val resolver = Resolver()
        resolver.setDabSId("e1c00098")

        assertEquals("ce1", resolver.resolveGCC().single().gcc)
    }

    // --- Resolution ----------------------------------------------------------------------------

    @Test
    fun `resolveGCC returns every adjacent country sharing the broadcast id`() {
        // Italy's adjacency list contains both '4:CH' and '4:VA', so a PI starting with '4' is
        // genuinely ambiguous and must yield both candidates.
        val resolver = Resolver()
        resolver.setIsoCountryCode("IT")
        resolver.setRdsPiCode("4123")

        val gccs = resolver.resolveGCC().map { it.gcc }.toSet()

        assertEquals(setOf("4e1", "4e2"), gccs)
    }

    @Test
    fun `resolveGCC exposes the parts a result was built from`() {
        val resolver = Resolver()
        resolver.setIsoCountryCode("CH")
        resolver.setRdsPiCode("D479")

        val result = resolver.resolveGCC().single()

        assertEquals("D", result.broadcastCountryCode)
        assertEquals("E0", result.ecc)
        assertEquals("DE", result.isoCountryCode)
        assertEquals("de0", result.gcc)
    }

    @Test
    fun `resolveGCC without a PI or SID fails`() {
        val resolver = Resolver()
        resolver.setIsoCountryCode("GB")

        assertThrows(IllegalStateException::class.java) { resolver.resolveGCC() }
    }

    @Test
    fun `resolveGCC without a country code or ECC fails`() {
        val resolver = Resolver()
        resolver.setRdsPiCode("c221")

        assertThrows(IllegalStateException::class.java) { resolver.resolveGCC() }
    }

    @Test
    fun `resolveGCC reports an unknown ISO country code`() {
        val resolver = Resolver()
        resolver.setIsoCountryCode("ZZ")
        resolver.setRdsPiCode("4479")

        assertThrows(ResolutionException::class.java) { resolver.resolveGCC() }
    }

    @Test
    fun `resolveGCC reports a combination that matches nothing`() {
        val resolver = Resolver()
        resolver.setIsoCountryCode("GB")
        resolver.setRdsPiCode("5000") // '5' is neither GB's id nor any neighbour's

        assertThrows(ResolutionException::class.java) { resolver.resolveGCC() }
    }

    @Test
    fun `resolveGCC reports an unmatched ECC`() {
        val resolver = Resolver()
        resolver.setExtendedCountryCode("FF")
        resolver.setRdsPiCode("c221")

        assertThrows(ResolutionException::class.java) { resolver.resolveGCC() }
    }

    // --- Value objects -------------------------------------------------------------------------

    @Test
    fun `Result derives a lower case gcc and compares by value`() {
        val result = Result("D", "E0", "DE")

        assertEquals("de0", result.gcc)
        assertEquals(result, Result("D", "E0", "DE"))
        assertEquals(result.hashCode(), Result("D", "E0", "DE").hashCode())
        assertNotEquals(result, Result("4", "E1", "CH"))
    }

    @Test
    fun `Country rejects mutation of its exposed collections`() {
        val country = Country("GB", "E1", mutableSetOf("C"), mutableSetOf("2:IE"))

        @Suppress("UNCHECKED_CAST")
        assertThrows(UnsupportedOperationException::class.java) {
            (country.countryIds() as MutableSet<String>).add("X")
        }
        assertEquals(setOf("C"), country.countryIds())
    }

    @Test
    fun `Country tolerates absent collections`() {
        val country = Country("GB", "E1", null, null)

        assertTrue(country.countryIds().isEmpty())
        assertTrue(country.nearbyCountries().isEmpty())
    }
}

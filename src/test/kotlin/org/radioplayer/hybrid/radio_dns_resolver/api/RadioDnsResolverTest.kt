package org.radioplayer.hybrid.radio_dns_resolver.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.radioplayer.hybrid.radio_dns_resolver.Resolver

/**
 * Behavioural tests for the public facade.
 *
 * All the expectations below are derived from the bundled `countries.csv`, so the interesting rows
 * are quoted in the comments to keep the assertions readable:
 *
 * ```
 * Switzerland,CH,E1,4,A:AT;F:FR;5:IT;9:LI;D:DE;1:DE
 * Germany,DE,E0,D;1,...
 * United Kingdom,GB,E1,C,6:BE;9:DK;F:FR;D:DE;1:DE;2:IE;8:NL
 * Malta,MT,E0,C,...
 * Italy,IT,E0,5,...;4:CH;...;4:VA
 * ```
 */
class RadioDnsResolverTest {

    // --- Warm-up -------------------------------------------------------------------------------

    @Test
    fun `warmUp loads the bundled country table`() = runBlocking {
        RadioDnsResolver.warmUp()
        assertTrue("the bundled CSV should have been parsed", Resolver.ensureLoaded() > 200)
    }

    @Test
    fun `warmUp is idempotent`() = runBlocking {
        RadioDnsResolver.warmUp()
        val afterFirst = Resolver.ensureLoaded()
        RadioDnsResolver.warmUp()

        assertEquals(afterFirst, Resolver.ensureLoaded())
    }

    // --- FM ------------------------------------------------------------------------------------

    @Test
    fun `resolveFmGcc uses the device country when the PI carries that country's id`() = runBlocking {
        // Switzerland's broadcast country id is '4' and its ECC is E1, so PI 4479 is a home broadcast.
        assertEquals("4e1", RadioDnsResolver.resolveFmGcc("CH", 0x4479))
    }

    @Test
    fun `resolveFmGcc resolves a cross-border broadcast to the neighbouring country`() = runBlocking {
        // The device is in Switzerland but the PI's first nibble is 'D', which is not a Swiss country
        // id. The resolver walks CH's adjacency list, finds 'D:DE' and returns Germany's GCC.
        assertEquals("de0", RadioDnsResolver.resolveFmGcc("CH", 0xD479))
    }

    @Test
    fun `resolveFmGcc formats the PI as four hex digits`() = runBlocking {
        // The PI is passed as an Int, so a value below 0x1000 must still be zero-padded to 4 digits
        // rather than shifting the country nibble. 0x0479 starts with '0', which no country claims.
        assertNull(RadioDnsResolver.resolveFmGcc("CH", 0x0479))
    }

    @Test
    fun `resolveFmGcc returns one of the candidates when the adjacency is ambiguous`() = runBlocking {
        // Italy lists two neighbours under broadcast country id '4': Switzerland (4e1) and Vatican
        // City (4e2). The facade exposes only the first candidate and the underlying collection is a
        // Set, so the only contract worth asserting is "a valid candidate".
        val gcc = RadioDnsResolver.resolveFmGcc("IT", 0x4123)

        assertTrue("unexpected gcc: $gcc", gcc in setOf("4e1", "4e2"))
    }

    @Test
    fun `resolveFmGcc disambiguates the US and Canada on their shared country code`() = runBlocking {
        // Annex A.2, NOTE: the RDS country code 'B' belongs to both countries and only the second
        // nibble tells them apart (B1, B8-BF = US / ECC A0; B2-B7 = Canada / ECC A1).
        assertEquals("ba0", RadioDnsResolver.resolveFmGcc("US", 0xB101))
        assertEquals("ba1", RadioDnsResolver.resolveFmGcc("CA", 0xB301))
        // And across the border, each way.
        assertEquals("ba1", RadioDnsResolver.resolveFmGcc("US", 0xB201))
        assertEquals("ba0", RadioDnsResolver.resolveFmGcc("CA", 0xB901))
    }

    @Test
    fun `resolveFmGcc works for countries with no bordering countries`() = runBlocking {
        assertEquals("9f1", RadioDnsResolver.resolveFmGcc("NZ", 0x9123)) // New Zealand
        assertEquals("ff1", RadioDnsResolver.resolveFmGcc("HK", 0xF123)) // Hong Kong
    }

    @Test
    fun `resolveFmGcc returns null for a malformed country code`() = runBlocking {
        assertNull(RadioDnsResolver.resolveFmGcc("XYZ", 0x4479))
    }

    @Test
    fun `resolveFmGcc returns null for an unknown country code`() = runBlocking {
        assertNull(RadioDnsResolver.resolveFmGcc("ZZ", 0x4479))
    }

    @Test
    fun `resolveFmGcc returns null when neither the country nor its neighbours match the PI`() = runBlocking {
        // '5' is neither the UK's own country id ('C') nor any of its neighbours'.
        assertNull(RadioDnsResolver.resolveFmGcc("GB", 0x5000))
    }

    // --- DAB -----------------------------------------------------------------------------------

    @Test
    fun `resolveDabGcc resolves a four character SID against the device country`() = runBlocking {
        assertEquals("ce1", RadioDnsResolver.resolveDabGcc(sid = "c221", isoCountryCode = "GB"))
    }

    @Test
    fun `resolveDabGcc resolves an eight character SID with no country hint`() = runBlocking {
        // An 8-char SID embeds the ECC (E1) in its first byte and the country id ('C') in the third
        // nibble, which is enough to identify the UK on its own.
        assertEquals("ce1", RadioDnsResolver.resolveDabGcc(sid = "e1c00098"))
    }

    @Test
    fun `resolveDabGcc prefers an explicit ECC over the device country`() = runBlocking {
        // Country id 'C' with ECC E0 is Malta, not the supplied GB (which would give ce1).
        assertEquals("ce0", RadioDnsResolver.resolveDabGcc(sid = "c221", isoCountryCode = "GB", ecc = "E0"))
    }

    @Test
    fun `resolveDabGcc returns null for a four character SID with no country hint`() = runBlocking {
        // Without an ECC or an ISO code a 4-char SID cannot identify a country.
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "c221"))
    }

    @Test
    fun `resolveDabGcc returns null for a malformed SID`() = runBlocking {
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "xyz", isoCountryCode = "GB"))
    }

    @Test
    fun `resolveDabGcc returns null for an unmatched ECC`() = runBlocking {
        // 'C' + FF is not a combination present in the lookup table.
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "c221", ecc = "FF"))
    }

    @Test
    fun `resolveDabGcc refuses a SID that does not follow the 32-bit layout`() = runBlocking {
        // ETSI EN 300 401 clause 6.3.1: a 32-bit SId is ECC (8) | country id (4) | service
        // reference (20). Neither field may be zero - the ECC is mandatory and 0 is not an assigned
        // country id - so these two are not wider spellings of the 16-bit SId c221, they are
        // identifiers the standard does not define.
        //
        // This class implements the standard, so the right answer is to resolve nothing.
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "0000c221", isoCountryCode = "GB"))
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "e100c221", isoCountryCode = "GB"))
        assertNull(RadioDnsResolver.resolveDabGcc(sid = "0000c221"))
    }

    @Test
    fun `resolveDabGcc keeps the SID's own ECC over the device country`() = runBlocking {
        // The head unit is in Germany, the SId is Italian (ECC E0, country id '5'). The device
        // country is a hint about the RECEIVER; the ECC in the SId identifies the BROADCASTER, so it
        // wins. Germany does not list Italy among its neighbours, so deferring to the hint -- which
        // is what setIsoCountryCode() silently did by clearing the ECC -- resolved to null instead.
        assertEquals("5e0", RadioDnsResolver.resolveDabGcc(sid = "e0505678", isoCountryCode = "DE"))
    }

    @Test
    fun `resolveDabGcc still lets an over-the-air ECC outrank the SID's own`() = runBlocking {
        // Country id 'C' with ECC E0 is Malta; the SId's own first byte says E1 (the UK).
        assertEquals("ce0", RadioDnsResolver.resolveDabGcc(sid = "e1c00098", ecc = "E0"))
    }

    @Test
    fun `resolveDabGcc accepts lower and upper case input alike`() = runBlocking {
        assertEquals(
            RadioDnsResolver.resolveDabGcc(sid = "C221", isoCountryCode = "gb"),
            RadioDnsResolver.resolveDabGcc(sid = "c221", isoCountryCode = "GB"),
        )
    }
}

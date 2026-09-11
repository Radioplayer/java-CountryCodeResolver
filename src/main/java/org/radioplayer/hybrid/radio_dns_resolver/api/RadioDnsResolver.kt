package org.radioplayer.hybrid.radio_dns_resolver.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.radioplayer.hybrid.radio_dns_resolver.ResolutionException
import org.radioplayer.hybrid.radio_dns_resolver.Resolver
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException

/**
 * Public facade for Global Country Code (GCC) resolution.
 *
 * This is the only class the Android module is expected to touch. All the heavy state (the country
 * lookup tables and the pre-compiled regular expressions) lives in [Resolver] and is built exactly
 * once, on first access, inside a JVM-guaranteed thread-safe static initialiser. Each call here
 * allocates its own short-lived [Resolver] instance, so the mutable per-call state is confined to
 * the calling coroutine and is never shared across threads.
 *
 * ### Threading
 * Resolution is pure CPU work (regex matching plus hash-map lookups), therefore it runs on
 * [Dispatchers.Default]. The only blocking I/O is the one-off `countries.csv` load backing
 * [Resolver]; call [warmUp] once at start-up to pay that cost on [Dispatchers.IO] instead of
 * stealing a computation thread on the first resolution.
 */
object RadioDnsResolver {

    private val logger: Logger = Logger.getLogger(RadioDnsResolver::class.java.name)

    /**
     * Eagerly triggers the one-off initialisation of the [Resolver] lookup tables.
     *
     * The first time [Resolver] is referenced its static initialiser reads the bundled
     * `countries.csv`, which is blocking I/O. Calling this once during application start-up runs
     * that load on [Dispatchers.IO], keeping it off the [Dispatchers.Default] pool used by the
     * actual resolutions.
     *
     * Idempotent and safe to call concurrently: the JVM class-initialisation lock guarantees the
     * CSV is parsed exactly once.
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        val count = Resolver.ensureLoaded()
        logger.fine("RadioDNS resolver warmed up with $count countries.")
    }

    /**
     * Resolves the GCC for an FM station.
     *
     * @param isoCountryCode ISO 3166-1 alpha-2 country code (e.g. `"IT"`, `"FR"`).
     * @param piCode Decimal RDS PI code received from the hardware.
     * @return The GCC (e.g. `"ce1"`) in lower case as per ETSI, or `null` if resolution fails.
     */
    suspend fun resolveFmGcc(isoCountryCode: String, piCode: Int): String? = withContext(Dispatchers.Default) {
        return@withContext try {
            // Instantiating the Resolver is essentially free thanks to the static lookup tables.
            val resolver = Resolver()
            resolver.setIsoCountryCode(isoCountryCode)
            resolver.setRdsPiCode(String.format("%04x", piCode))

            // Return only the GCC of the first (most likely) result, lower-cased as per ETSI TS 103 270.
            resolver.resolveGCC().firstOrNull()?.gcc?.lowercase()
        } catch (e: ResolutionException) {
            logger.log(Level.FINE, "FM GCC resolution found no match (country=$isoCountryCode, pi=$piCode)", e)
            null
        } catch (e: IllegalArgumentException) {
            logger.log(Level.FINE, "FM GCC resolution rejected the input (country=$isoCountryCode, pi=$piCode)", e)
            null
        } catch (e: CancellationException) {
            throw e // Never swallow structured-concurrency cancellation.
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Unexpected error resolving FM GCC (country=$isoCountryCode, pi=$piCode)", e)
            null
        }
    }

    /**
     * Resolves the GCC for a DAB/DAB+ station.
     *
     * An 8-character [sid] embeds the BROADCASTER's ECC, whereas [isoCountryCode] only says where the
     * RECEIVER currently is - the two disagree for every foreign station, so the embedded ECC wins
     * over the hint. An [ecc] received over the air still outranks both.
     *
     * @param sid Service identifier (4 or 8 hexadecimal characters).
     * @param isoCountryCode Optional; ignored when [sid] is a full-width 32-bit SId (it already embeds the ECC).
     * @param ecc Optional Extended Country Code, when received over the air.
     * @return The GCC in lower case, or `null` if resolution fails.
     */
    suspend fun resolveDabGcc(sid: String, isoCountryCode: String? = null, ecc: String? = null): String? = withContext(Dispatchers.Default) {
        return@withContext try {
            val resolver = Resolver()
            resolver.setDabSId(sid)

            // Priority: the over-the-air ECC > the ECC EMBEDDED IN THE SID > the ISO hint.
            //
            // The last demotion is the one that matters. [Resolver.setDabSId] has already derived
            // the SId's own ECC when it carries one, and the setters are last-write-wins:
            // `setIsoCountryCode` in particular CLEARS the ECC. Calling it unconditionally - which
            // is what this did - therefore threw the BROADCASTER's country away and resolved
            // against the RECEIVER's instead, so every station from a country the head unit is not
            // currently in stopped resolving at all.
            when {
                ecc != null -> resolver.setExtendedCountryCode(ecc)
                // The SId embeds its own ECC: that beats a mere hint about where the receiver is.
                resolver.hasCountryContext() -> Unit
                isoCountryCode != null -> resolver.setIsoCountryCode(isoCountryCode)
                // Nothing left to derive a country from.
                else -> return@withContext null
            }

            resolver.resolveGCC().firstOrNull()?.gcc?.lowercase()
        } catch (e: ResolutionException) {
            logger.log(Level.FINE, "DAB GCC resolution found no match (sid=$sid, country=$isoCountryCode, ecc=$ecc)", e)
            null
        } catch (e: IllegalArgumentException) {
            logger.log(Level.FINE, "DAB GCC resolution rejected the input (sid=$sid, country=$isoCountryCode, ecc=$ecc)", e)
            null
        } catch (e: CancellationException) {
            throw e // Never swallow structured-concurrency cancellation.
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Unexpected error resolving DAB GCC (sid=$sid, country=$isoCountryCode, ecc=$ecc)", e)
            null
        }
    }
}

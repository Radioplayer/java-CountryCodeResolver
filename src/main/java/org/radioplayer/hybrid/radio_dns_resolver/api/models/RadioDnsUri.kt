package org.radioplayer.hybrid.radio_dns_resolver.api.models

sealed class RadioDnsUri {

    /** The URI, formatted and normalised per the ETSI TS 103 270 standard. */
    abstract val uriString: String

    /**
     * Bearer URI for an analogue FM station.
     * ETSI format: `fm:<gcc>.<pi>.<frequency>`
     */
    data class Fm(
        val gcc: String,      // Global Country Code (3 lower-case hex characters)
        val pi: String,       // Programme Identification (4 lower-case hex characters)
        val frequency: String // Frequency in units of 10 kHz (5 digits, e.g. 09580 for 95.8 MHz)
    ) : RadioDnsUri() {
        init {
            require(gcc.matches(Regex("^[0-9a-f]{3}$"))) { "FM GCC must be 3 lower-case hexadecimal characters." }
            require(pi.matches(Regex("^[0-9a-f]{4}$"))) { "FM PI must be 4 lower-case hexadecimal characters." }
            require(frequency.matches(Regex("^[0-9]{5}$"))) { "FM Frequency must be 5 decimal digits (e.g. 09580)." }
        }

        override val uriString: String
            get() = "fm:$gcc.$pi.$frequency"
    }

    /**
     * Bearer URI for a digital DAB/DAB+ station.
     * ETSI format: `dab:<gcc>.<eid>.<sid>.<scids>`
     */
    data class Dab(
        val gcc: String,   // Global Country Code (3 lower-case hex characters)
        val eid: String,   // Ensemble Identifier (4 lower-case hex characters)
        val sid: String,   // Service Identifier (4 or 8 lower-case hex characters)
        val scids: String  // Service Component Identifier (1 or 3 lower-case hex characters)
    ) : RadioDnsUri() {
        init {
            require(gcc.matches(Regex("^[0-9a-f]{3}$"))) { "DAB GCC must be 3 lower-case hexadecimal characters." }
            require(eid.matches(Regex("^[0-9a-f]{4}$"))) { "DAB EID must be 4 lower-case hexadecimal characters." }
            require(sid.matches(Regex("^([0-9a-f]{4}|[0-9a-f]{8})$"))) { "DAB SID must be 4 or 8 lower-case hexadecimal characters." }
            require(scids.matches(Regex("^([0-9a-f]{1}|[0-9a-f]{3})$"))) { "DAB SCIDS must be 1 or 3 lower-case hexadecimal characters." }
        }

        override val uriString: String
            get() = "dab:$gcc.$eid.$sid.$scids"
    }

    companion object {
        /**
         * Factory method that rebuilds the strongly-typed object from its string form.
         */
        fun parse(uri: String): RadioDnsUri {
            val cleanUri = uri.trim().lowercase()
            return when {
                cleanUri.startsWith("fm:") -> {
                    val parts = cleanUri.removePrefix("fm:").split(".")
                    require(parts.size == 3) { "Invalid FM URI format. Expected fm:<gcc>.<pi>.<frequency>" }
                    Fm(gcc = parts[0], pi = parts[1], frequency = parts[2])
                }
                cleanUri.startsWith("dab:") -> {
                    val parts = cleanUri.removePrefix("dab:").split(".")
                    require(parts.size == 4) { "Invalid DAB URI format. Expected dab:<gcc>.<eid>.<sid>.<scids>" }
                    Dab(gcc = parts[0], eid = parts[1], sid = parts[2], scids = parts[3])
                }
                else -> throw IllegalArgumentException("Unsupported or unknown URI scheme: $uri")
            }
        }
    }
}

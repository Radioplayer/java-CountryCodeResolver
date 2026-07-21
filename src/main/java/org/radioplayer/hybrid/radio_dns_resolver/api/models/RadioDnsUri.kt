package org.radioplayer.hybrid.radio_dns_resolver.api.models

sealed class RadioDnsUri {

    /** The URI, formatted and normalised per the ETSI TS 103 270 standard. */
    abstract val uriString: String

    /**
     * Bearer URI for an analogue FM station.
     *
     * ETSI TS 103 270 clause 5.1.1.4: `fm:<gcc>.<pi>.<frequency>`
     */
    data class Fm(
        val gcc: String,      // Global Country Code (3 lower-case hex characters)
        val pi: String,       // Programme Identification (4 lower-case hex characters)
        val frequency: String // 5 digits, e.g. 09580 for 95.8 MHz, or [ANY_FREQUENCY]
    ) : RadioDnsUri() {
        init {
            require(gcc.matches(GCC_REGEX)) { "FM GCC must be 3 lower-case hexadecimal characters." }
            require(pi.matches(PI_REGEX)) { "FM PI must be 4 lower-case hexadecimal characters." }
            require(frequency == ANY_FREQUENCY || frequency.matches(FREQUENCY_REGEX)) {
                "FM Frequency must be 5 decimal digits (e.g. 09580) or \"$ANY_FREQUENCY\" for any frequency."
            }
        }

        override val uriString: String
            get() = "fm:$gcc.$pi.$frequency"
    }

    /**
     * Bearer URI for a digital DAB/DAB+ station.
     *
     * ETSI TS 103 270 clause 5.1.2.4: `dab:<gcc>.<eid>.<sid>.<scids>[.<uatype>]`
     */
    data class Dab(
        val gcc: String,          // Global Country Code (3 lower-case hex characters)
        val eid: String,          // Ensemble Identifier (4 lower-case hex characters)
        val sid: String,          // Service Identifier (4 or 8 lower-case hex characters)
        val scids: String,        // Service Component Identifier (1 lower-case hex character)
        val uatype: String? = null // User Application Type (3 lower-case hex characters)
    ) : RadioDnsUri() {
        init {
            require(gcc.matches(GCC_REGEX)) { "DAB GCC must be 3 lower-case hexadecimal characters." }
            require(eid.matches(EID_REGEX)) { "DAB EId must be 4 lower-case hexadecimal characters." }
            require(sid.matches(SID_REGEX)) { "DAB SId must be 4 or 8 lower-case hexadecimal characters." }
            require(scids.matches(SCIDS_REGEX)) { "DAB SCIdS must be 1 lower-case hexadecimal character." }
            require(uatype == null || uatype.matches(UATYPE_REGEX)) {
                "DAB UAtype must be 3 lower-case hexadecimal characters."
            }
        }

        override val uriString: String
            get() = if (uatype == null) {
                "dab:$gcc.$eid.$sid.$scids"
            } else {
                // The UAtype is mandatory for data services and for the data components of audio
                // services, and omitted otherwise.
                "dab:$gcc.$eid.$sid.$scids.$uatype"
            }
    }

    companion object {
        /**
         * Frequency placeholder meaning "any frequency": the device is expected to locate the
         * source from the PI code alone (ETSI TS 103 270 clause 5.1.1.4).
         */
        const val ANY_FREQUENCY = "*"

        private val GCC_REGEX = Regex("^[0-9a-f]{3}$")
        private val PI_REGEX = Regex("^[0-9a-f]{4}$")
        private val FREQUENCY_REGEX = Regex("^[0-9]{5}$")
        private val EID_REGEX = Regex("^[0-9a-f]{4}$")
        private val SID_REGEX = Regex("^([0-9a-f]{4}|[0-9a-f]{8})$")
        private val SCIDS_REGEX = Regex("^[0-9a-f]$")
        private val UATYPE_REGEX = Regex("^[0-9a-f]{3}$")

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
                    // The trailing UAtype is optional, hence 4 or 5 components.
                    require(parts.size == 4 || parts.size == 5) {
                        "Invalid DAB URI format. Expected dab:<gcc>.<eid>.<sid>.<scids>[.<uatype>]"
                    }
                    Dab(
                        gcc = parts[0],
                        eid = parts[1],
                        sid = parts[2],
                        scids = parts[3],
                        uatype = parts.getOrNull(4),
                    )
                }
                else -> throw IllegalArgumentException("Unsupported or unknown URI scheme: $uri")
            }
        }
    }
}

package org.radioplayer.hybrid.radio_dns_resolver;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Optimised GCC resolver.
 *
 * <p>The country data is loaded into memory and the regular expressions are compiled exactly once,
 * in the static initialiser. Lookups are backed by {@link Map}/{@link Set} for O(1) access.
 *
 * <h2>Thread-safety</h2>
 * The static lookup tables are populated only during class initialisation (a JVM-serialised event
 * with a happens-before edge to every later use), and are read-only afterwards, so concurrent
 * resolutions are safe. Per-call state lives in instance fields; callers are expected to use a fresh
 * {@link Resolver} per resolution rather than sharing one instance across threads.
 */
public class Resolver {

    private static final Logger LOGGER = Logger.getLogger(Resolver.class.getName());

    // STATIC CACHE: populated once, on first use of the class, then read-only.
    private static final Map<String, Country> COUNTRY_LOOKUP = new HashMap<>();
    private static final Map<String, Country> GCC_LOOKUP = new HashMap<>();

    // PRE-COMPILED REGEXES: avoid per-call compilation overhead in the setters.
    private static final Pattern ISO_PATTERN = Pattern.compile("^[A-Za-z]{2}$");
    private static final Pattern ECC_PATTERN = Pattern.compile("^[0-9A-Fa-f]{2}$");
    private static final Pattern PI_PATTERN = Pattern.compile("^[0-9A-Fa-f]{4}$");
    private static final Pattern SID_PATTERN = Pattern.compile("^([0-9A-Fa-f]{4}|[0-9A-Fa-f]{8})$");

    // Static loading of the CSV data.
    static {
        loadCsvData();
    }

    private static void loadCsvData() {
        try (InputStream in = Resolver.class.getResourceAsStream("/countries.csv")) {
            if (in == null) {
                LOGGER.severe("countries.csv was not found on the classpath; GCC resolution will always fail.");
                return;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    // The -1 limit keeps trailing empty fields. Countries with no bordering
                    // countries (Bermuda, Hong Kong, Macau, New Zealand, Saint Helena) have an
                    // empty last column; without it they yield 4 parts and are silently dropped.
                    String[] parts = line.split(",", -1);
                    if (parts.length < 5) continue; // Skip malformed rows.

                    // Store the id lists as SETs for O(1) membership checks.
                    Set<String> countryIds = csvArrayToSet(parts[3]);
                    Set<String> nearby = csvArrayToSet(parts[4]);

                    Country country = new Country(parts[1], parts[2], countryIds, nearby);

                    String isoCode = country.isoCountryCode().toUpperCase(Locale.US);
                    COUNTRY_LOOKUP.put(isoCode, country);

                    for (String id : countryIds) {
                        GCC_LOOKUP.put((id + country.ecc()).toUpperCase(Locale.US), country);

                        // Two-nibble country ids (the RDS code 'B' shared by the US and Canada)
                        // stay reachable through their leading nibble alone: per ETSI TS 103 270
                        // clause A.1 a GCC is always 1-char country code + 2-char ECC, and the ECC
                        // by itself already identifies the country. putIfAbsent so that a genuine
                        // single-nibble id always wins.
                        if (id.length() > 1) {
                            GCC_LOOKUP.putIfAbsent((id.charAt(0) + country.ecc()).toUpperCase(Locale.US), country);
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Failed to load countries.csv; GCC resolution will always fail.", e);
        }

        if (COUNTRY_LOOKUP.isEmpty()) {
            LOGGER.severe("countries.csv produced no usable rows; GCC resolution will always fail.");
        } else {
            LOGGER.log(Level.INFO, "Loaded " + COUNTRY_LOOKUP.size() + " countries for RadioDNS GCC resolution.");
        }
    }

    private static Set<String> csvArrayToSet(String array) {
        if (array == null || array.isEmpty()) {
            return Collections.emptySet();
        }
        return new HashSet<>(Arrays.asList(array.split(";")));
    }

    /**
     * Forces the one-off static initialisation (the {@code countries.csv} load) to complete.
     *
     * <p>Reading a static field is enough to trigger class initialisation, so this method exists to
     * make that intent explicit and callable during warm-up. It is idempotent and thread-safe.
     *
     * @return the number of countries currently loaded (0 if the CSV could not be read).
     */
    public static int ensureLoaded() {
        return COUNTRY_LOOKUP.size();
    }

    // --- INSTANCE STATE (confined to a single resolution) ---
    private String mIsoCountryCode = null;
    private String mEcc = null;
    private String mDabSId = null;
    private String mRdsPi = null;

    public Resolver() {
        // The constructor is intentionally cheap: it performs no I/O.
    }

    public void setIsoCountryCode(String isoCountryCode) {
        if (isoCountryCode == null || !ISO_PATTERN.matcher(isoCountryCode).matches()) {
            throw new IllegalArgumentException("Must be an ISO 3166-1 alpha-2 country code");
        }
        mEcc = null;
        mIsoCountryCode = isoCountryCode.toUpperCase(Locale.US);
    }

    public void setExtendedCountryCode(String ecc) {
        if (ecc == null || !ECC_PATTERN.matcher(ecc).matches()) {
            throw new IllegalArgumentException("Must be a valid hexadecimal ECC");
        }
        mEcc = ecc.toUpperCase(Locale.US);
        mIsoCountryCode = null;
    }

    public void setRdsPiCode(String rdsPi) {
        if (rdsPi == null || !PI_PATTERN.matcher(rdsPi).matches()) {
            throw new IllegalArgumentException("Must be a valid hexadecimal RDS PI Code");
        }
        mRdsPi = rdsPi.toUpperCase(Locale.US);
        mDabSId = null;
    }

    public void setDabSId(String dabSId) {
        if (dabSId == null || !SID_PATTERN.matcher(dabSId).matches()) {
            throw new IllegalArgumentException("Must be a valid 4 or 8-character hex DAB SId");
        }
        mRdsPi = null;
        mDabSId = dabSId.toUpperCase(Locale.US);

        // ETSI EN 300 401 clause 6.3.1: a 32-bit SId is ECC (8) | country id (4) | service
        // reference (20), so an 8-character one always carries its own ECC in the top byte.
        // Identifiers that do not obey that layout are not normalised here: this class implements
        // the standard, and repairing what a tuner reports is the caller's business.
        if (mDabSId.length() == 8) {
            mEcc = mDabSId.substring(0, 2);
            mIsoCountryCode = null;
        }
    }

    /**
     * Whether this resolver already knows which country to resolve against - set explicitly, or
     * derived from an 8-character SId that embeds its own ECC.
     *
     * Callers use it to avoid overwriting the broadcaster's own country with a weaker hint: the
     * setters are last-write-wins and {@link #setIsoCountryCode(String)} in particular CLEARS the
     * ECC, so calling it after {@link #setDabSId(String)} would silently discard the more
     * authoritative answer.
     */
    public boolean hasCountryContext() {
        return mEcc != null || mIsoCountryCode != null;
    }

    public List<Result> resolveGCC() throws ResolutionException {
        String broadcastCountryId;

        // First TWO nibbles of the RDS/RBDS PI code ("CC2" in figure A.1 of ETSI TS 103 270).
        // Some country ids are shared by two countries -- the RDS code 'B' belongs to both the US
        // and Canada -- and only the second nibble tells them apart (annex A.2, NOTE). It stays
        // null for DAB, where the standard defines no such rule.
        String extendedCountryId = null;

        if (mRdsPi != null) {
            broadcastCountryId = String.valueOf(mRdsPi.charAt(0));
            extendedCountryId = mRdsPi.substring(0, 2);
        } else if (mDabSId != null && mDabSId.length() == 4) {
            broadcastCountryId = String.valueOf(mDabSId.charAt(0));
        } else if (mDabSId != null && mDabSId.length() == 8) {
            // ECC (8) | country id (4) | service reference (20): the country id is the third
            // nibble. A SId that does not follow that layout simply resolves to nothing here, which
            // is the correct answer for an identifier the standard does not define.
            broadcastCountryId = String.valueOf(mDabSId.charAt(2));
        } else {
            throw new IllegalStateException("RDS PI OR SId must be set before resolving");
        }

        if (mIsoCountryCode != null) {
            return resolveGCCWithCountryCode(mIsoCountryCode, broadcastCountryId, extendedCountryId);
        } else if (mEcc != null) {
            return resolveGCCWithECC(mEcc, broadcastCountryId);
        } else {
            throw new IllegalStateException("ISO Country Code OR ECC value must be set before resolving");
        }
    }

    private List<Result> resolveGCCWithECC(String ecc, String broadcastCountryCode) throws ResolutionException {
        Country country = GCC_LOOKUP.get(broadcastCountryCode + ecc);
        if (country == null) {
            throw new ResolutionException("No match found in lookup table for GCC: " + broadcastCountryCode + ecc);
        }
        return Collections.singletonList(new Result(broadcastCountryCode, ecc, country.isoCountryCode()));
    }

    private List<Result> resolveGCCWithCountryCode(String isoCountryCode, String broadcastCountryCode, String extendedCountryCode) throws ResolutionException {
        Country reportedCountry = COUNTRY_LOOKUP.get(isoCountryCode);

        if (reportedCountry == null) {
            throw new ResolutionException("Supplied ISO Country Code is not recognised");
        }

        List<Result> resultList = new ArrayList<>();

        // getCountryIds() is a Set, so this membership check is O(1).
        if (matchesCountryId(reportedCountry.countryIds(), broadcastCountryCode, extendedCountryCode)) {
            resultList.add(new Result(broadcastCountryCode, reportedCountry.ecc(), reportedCountry.isoCountryCode()));
        } else {
            // Search the neighbouring countries.
            for (String nearbyCountry : reportedCountry.nearbyCountries()) {
                String[] countryParts = nearbyCountry.split(":");
                // Guard against malformed "<code>:<iso>" entries in the CSV.
                if (countryParts.length != 2) {
                    continue;
                }
                if (broadcastCountryCode.equals(countryParts[0]) || countryParts[0].equals(extendedCountryCode)) {
                    Country adjacent = COUNTRY_LOOKUP.get(countryParts[1]);
                    if (adjacent != null) {
                        // Always the single-nibble code: a GCC is 1-char country code + 2-char ECC,
                        // even when the two-nibble form is what selected this neighbour.
                        resultList.add(new Result(broadcastCountryCode, adjacent.ecc(), countryParts[1]));
                    }
                }
            }
        }

        if (resultList.isEmpty()) {
            throw new ResolutionException("No match found in lookup table resolving by ISO code");
        }

        return resultList;
    }

    /**
     * Tells whether a country owns the received broadcast country code.
     *
     * <p>Matching is attempted on the single-nibble code first and then on the two-nibble form,
     * which is what distinguishes the US ({@code B1}, {@code B8}-{@code BF}) from Canada
     * ({@code B2}-{@code B7}) on their shared RDS country code 'B'.
     *
     * @param extendedCountryCode the two-nibble form, or {@code null} when it does not apply (DAB).
     */
    private static boolean matchesCountryId(Set<String> countryIds, String broadcastCountryCode, String extendedCountryCode) {
        return countryIds.contains(broadcastCountryCode)
                || (extendedCountryCode != null && countryIds.contains(extendedCountryCode));
    }
}

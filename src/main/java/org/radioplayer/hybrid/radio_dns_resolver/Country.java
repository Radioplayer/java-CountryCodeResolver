package org.radioplayer.hybrid.radio_dns_resolver;

import java.util.Collections;
import java.util.Set;

/**
 * Immutable, lookup-optimised representation of a country for RadioDNS resolution.
 *
 * <ul>
 *   <li>All fields are {@code final} to guarantee thread-safety.</li>
 *   <li>Uses {@code Set} instead of {@code List} for O(1) lookups.</li>
 *   <li>Wraps the sets with {@link Collections#unmodifiableSet} to prevent accidental external mutation.</li>
 * </ul>
 */
public record Country(String isoCountryCode, String ecc, Set<String> countryIds,
					  Set<String> nearbyCountries) {
	public Country(String isoCountryCode, String ecc, Set<String> countryIds, Set<String> nearbyCountries) {
		this.isoCountryCode = isoCountryCode;
		this.ecc = ecc;

		// Null-safety plus "freezing" of the collection to guarantee the
		// object's absolute immutability.
		this.countryIds = countryIds != null
				? Collections.unmodifiableSet(countryIds)
				: Collections.emptySet();

		this.nearbyCountries = nearbyCountries != null
				? Collections.unmodifiableSet(nearbyCountries)
				: Collections.emptySet();
	}


}
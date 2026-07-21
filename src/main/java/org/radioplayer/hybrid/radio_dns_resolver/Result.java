/*
 * Copyright (c) 2014 Global Radio UK Limited
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.radioplayer.hybrid.radio_dns_resolver;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable value object holding a single GCC resolution result.
 *
 * <p>All fields are {@code final}, so an instance is safe to publish across threads.
 *
 * @author Byrion Smith &lt;byrion.smith@thisisglobal.com&gt;
 * @version 1.0
 */
public class Result {
	public final String broadcastCountryCode;
	public final String ecc;
	public final String isoCountryCode;
	public final String gcc;

	public Result(String broadcastCountryCode, String ecc, String isoCountryCode) {
		this.broadcastCountryCode = broadcastCountryCode;
		this.ecc = ecc;
		this.isoCountryCode = isoCountryCode;
		this.gcc = (broadcastCountryCode + ecc).toLowerCase(Locale.ENGLISH);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) return true;
		if (!(obj instanceof Result other)) return false;
		return Objects.equals(broadcastCountryCode, other.broadcastCountryCode)
				&& Objects.equals(ecc, other.ecc)
				&& Objects.equals(isoCountryCode, other.isoCountryCode)
				&& Objects.equals(gcc, other.gcc);
	}

	@Override
	public int hashCode() {
		return Objects.hash(broadcastCountryCode, ecc, isoCountryCode, gcc);
	}
}

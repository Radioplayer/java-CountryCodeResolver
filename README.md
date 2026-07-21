radio-dns-resolver
==================

Version 1.0 · Kotlin fork

### Introduction

This library helps with RadioDNS lookups by resolving the Global Country Code (GCC) value required
to identify a radio service being consumed.

It is common for FM broadcasts to lack the RDS ECC, a field which would otherwise confirm the country
of origin of the broadcast. Other information such as the physical location of the device could be
used on its own, however that doesn't consider the scenario of being on or close to a country border.
This library enables the accurate resolution of the country of origin by taking as inputs the RDS PI
or DAB SID and the two-letter country code of the physical location of the radio device (or the
Extended Country Code, ECC).

For more information about RadioDNS, please see the official documentation:
[https://radiodns.org/developers/](https://radiodns.org/developers/)

### About this fork

This is a fork of Global Radio's original
[java-CountryCodeResolver](https://github.com/radiodns/java-CountryCodeResolver). The original,
Apache-2.0-licensed Java resolver is preserved under `org.radioplayer.hybrid.radio_dns_resolver`
(`Resolver`, `Result`, `Country`, `ResolutionException`).

On top of it this fork adds:

- **A Kotlin coroutine-friendly facade** — `RadioDnsResolver`, the single entry point most callers
  need. It hides the mutable per-call `Resolver` state, runs resolution off the main thread, and
  returns just the GCC as a nullable `String` instead of throwing.
- **Typed bearer URIs** — `RadioDnsUri`, a sealed class that builds and parses the ETSI TS 103 270
  `fm:` and `dab:` bearer URI strings, with validation.
- **A self-contained Gradle build** — the module can be built on its own or mounted as a git
  submodule (see below).
- **Conformance fixes** against ETSI TS 103 270 V1.4.1, listed below.

#### Conformance fixes over upstream

Auditing the upstream resolver against the standard turned up three defects, each now covered by a
regression test:

- **Five countries were silently dropped from the lookup table.** `String.split(",")` discards
  trailing empty fields, so the rows whose adjacency column is empty — Bermuda, Hong Kong, Macau,
  New Zealand, Saint Helena — produced four columns and were skipped. They resolved to nothing, on
  both the ISO and the ECC path. The loader now splits with a `-1` limit; 231 of 231 rows load.
- **The US and Canada were not disambiguated.** Annex A.2 notes that the RDS country code `B` is
  shared: PI codes beginning `B1` and `B8`–`BF` belong to the United States, `B2`–`B7` to Canada, so
  the *first two* nibbles have to be considered. The resolver only ever read the first one, which
  made the two-nibble entries already present in the data unreachable: a receiver in the US resolved
  nothing at all for any PI starting with `B`, and one in Canada always resolved to the US — silently
  wrong for Canadian allocations. Resolution now follows figure A.1 (CC, then CC2), and the
  US/Canada adjacency rows were completed to match table A.1.
- **The DAB bearer URI could not carry a UAtype.** Clause 5.1.2.4 defines
  `dab:<gcc>.<eid>.<sid>.<scids>[.<uatype>]`, with the UAtype mandatory for data services, and
  table 5 makes the SCIdS a *single* hexadecimal character. `RadioDnsUri` had no UAtype at all and
  accepted a 3-character SCIdS instead, so the standard's own example
  `dab:ce1.c185.e1c00098.0.004` was rejected. The FM `*` wildcard frequency of clause 5.1.1.4 was
  rejected too. Both are now supported.

### Getting Started

The module is a plain Kotlin/JVM library (`java-library` + `kotlin("jvm")`); its only external
dependency is `kotlinx-coroutines-core`.

#### As a git submodule

The repository is laid out so that the Gradle module lives at the **root** of the repo
(`build.gradle.kts` + `src/` directly there). Mount it in a host build and include it:

```bash
git submodule add <repo-url> radio-dns-resolver
```

```kotlin
// host settings.gradle.kts
include(":radio-dns-resolver")
```

```kotlin
// consumer build.gradle.kts
dependencies {
    implementation(project(":radio-dns-resolver"))
}
```

When mounted this way the module's own `settings.gradle.kts` is **not** evaluated — the host's
settings are what count. That file exists only so the repo stays buildable on its own.

#### Standalone

```bash
./gradlew build
```

The bundled Gradle wrapper provisions a JDK 21 toolchain automatically.

### Tests

```bash
./gradlew test          # standalone
./gradlew :radio-dns-resolver:test   # from a host build
```

The suite (JUnit 4, in `src/test/kotlin`) covers the Kotlin facade, the bearer URI value objects and
the underlying Java resolver. Expectations come from two places: the normative examples of the
standard, and the bundled `countries.csv` — for the latter, the rows a test depends on are quoted in
its comments.

| Test class              | Focus                                                                       |
|-------------------------|-----------------------------------------------------------------------------|
| `RadioDnsResolverTest`  | Home vs. cross-border FM resolution, US/Canada disambiguation, DAB 4/8-char SIds, ECC precedence, warm-up, the `null` contract |
| `RadioDnsUriTest`       | The normative URI examples of tables 4 and 8, component validation, `parse()` round-trips and normalisation |
| `ResolverTest`          | The clause A.1 examples, dataset completeness, annex A.2 shared country codes, setter validation, multi-candidate results, the exception contract |

Suspend functions are driven with plain `runBlocking`: resolution is pure CPU work, so there is no
virtual time to control and `kotlinx-coroutines-test` is not needed.

### Kotlin API

`RadioDnsResolver` is a stateless `object` and is the recommended entry point. All resolution
functions are `suspend` and return the GCC (lower-cased per ETSI) or `null` when no match is found —
invalid input and "no match" are reported as `null` rather than as exceptions.

```kotlin
import org.radioplayer.hybrid.radio_dns_resolver.api.RadioDnsResolver

// Optional: pay the one-off countries.csv load cost up front, on Dispatchers.IO.
RadioDnsResolver.warmUp()

// FM: ISO country code of the device + the RDS PI code from the hardware.
val home = RadioDnsResolver.resolveFmGcc(isoCountryCode = "CH", piCode = 0x4479)   // "4e1"
val border = RadioDnsResolver.resolveFmGcc(isoCountryCode = "CH", piCode = 0xD479) // "de0"

// DAB/DAB+: a 4- or 8-char hex Service Identifier.
// Provide an ISO country code or ECC for a 4-char SID; an 8-char SID already embeds the ECC.
val dabGcc = RadioDnsResolver.resolveDabGcc(sid = "c221", isoCountryCode = "GB")
val dabGccSelfContained = RadioDnsResolver.resolveDabGcc(sid = "e1c00098")
```

In the FM examples above the radio device has located itself within Switzerland (`CH`). In the first
call the PI's leading nibble is `4` — Switzerland's own Country ID — so the broadcast is a home one
and resolves to `4e1` (`4` plus Switzerland's ECC `E1`). In the second call the leading nibble is `D`,
which is *not* a Swiss Country ID: the library walks Switzerland's adjacency list, identifies the
broadcast as a German station and returns `de0`, assuming the device must be near the border.

> **Note on the upstream example.** The corresponding example in the original README is internally
> inconsistent: it pairs the PI `4479` with the claim that the leading nibble is not Switzerland's
> Country ID of `4`, and then reports `de0`. `4479` is in fact a home broadcast and resolves to `4e1`;
> the cross-border story needs a PI whose leading nibble is `D`. Both cases are pinned by tests here.

#### Building bearer URIs

`RadioDnsUri` turns a resolved GCC (plus the other broadcast parameters) into a validated,
ETSI-compliant bearer URI string, and parses one back:

```kotlin
import org.radioplayer.hybrid.radio_dns_resolver.api.models.RadioDnsUri

val fm = RadioDnsUri.Fm(gcc = "ce1", pi = "c586", frequency = "09580")
fm.uriString    // "fm:ce1.c586.09580"   (95,8 MHz -> 5 characters, leading zero below 100 MHz)

// "*" means "any frequency": the device locates the source from the PI code alone.
val anyFrequency = RadioDnsUri.Fm(gcc = "ce1", pi = "c201", frequency = RadioDnsUri.ANY_FREQUENCY)
anyFrequency.uriString    // "fm:ce1.c201.*"

val dab = RadioDnsUri.Dab(gcc = "ce1", eid = "c18c", sid = "cc86", scids = "0")
dab.uriString    // "dab:ce1.c18c.cc86.0"

// The UAtype is optional, and mandatory for data services or the data components of audio services.
val dataComponent = RadioDnsUri.Dab(gcc = "ce1", eid = "c185", sid = "e1c00098", scids = "0", uatype = "004")
dataComponent.uriString    // "dab:ce1.c185.e1c00098.0.004"

val parsed = RadioDnsUri.parse("fm:ce1.c586.09580")   // -> RadioDnsUri.Fm
```

Every example above is a normative one, taken from table 4 (FM) and table 8 (DAB) of the standard;
the test suite renders and re-parses each of them.

#### Scope within the standard

This library covers annex A (deriving the GCC, with and without a received ECC) and the bearerURI
construction of clauses 5.1.1.4 and 5.1.2.4. It deliberately stops there. Not implemented:

| Part of ETSI TS 103 270 | Status |
|-------------------------|--------|
| Annex A — GCC derivation, FM and DAB | implemented |
| bearerURI, `fm:` and `dab:` | implemented |
| RadioDNS FQDN construction (5.1.1.2, 5.1.2.2) | not implemented |
| ServiceIdentifier construction (5.1.1.3, 5.1.2.3) | not implemented |
| DNS resolution of the Authoritative FQDN (5.2) | out of scope — no networking here |
| DRM, AMSS and IBOC bearers (5.1.3 – 5.1.5) | not modelled; `parse()` rejects `drm:`, `amss:`, `hd:` |
| IP-streamed services and SPI SI (clauses 6, 7) | out of scope |

One caveat worth knowing when consuming the facade: resolution by ISO country code can legitimately
produce **several** candidates, because a country may border two countries that share a broadcast
country id — Italy lists both `4:CH` (Switzerland, `4e1`) and `4:VA` (Vatican City, `4e2`). The raw
`Resolver` returns them all; `RadioDnsResolver` surfaces only the first, and the underlying
collection is unordered, so which one you get is not a contract to rely on.

### Underlying Java API

The Kotlin facade delegates to the original `Resolver`, which remains available for advanced use
(e.g. when you need the full list of candidate `Result`s rather than just the first GCC). The four
values which can be set are:

1. An ISO 3166-1 alpha-2 two-letter country code representing the country the radio device is
   physically located within — obtainable via GPS, cell triangulation, etc. (2-character string).
2. The ECC received from broadcast (2-character hexadecimal string).
3. The RDS PI Code received from FM broadcast (4-character hexadecimal string).
4. The DAB SID received from DAB broadcast (4- or 8-character hexadecimal string).

If a 32-bit (8-character hexadecimal) DAB SID is provided it is the only value which needs to be set.
In all other cases a combination of the first or second value, and the third or fourth value, must be
set for a successful resolution.

`resolveGCC()` returns a `List<Result>`, each including the Global Country Code for the country
matching the combination. In most cases the list contains a single result, though more may be
returned: a device in Italy receiving a PI that starts with `4` matches two entries in Italy's
adjacency list — Switzerland (`4e1`) and Vatican City (`4e2`). That ambiguity is why the raw resolver
returns a list, and why `RadioDnsResolver`, which surfaces only the first entry, should not be relied
upon to pick a particular one of several equally valid candidates.

```java
try {
    Resolver resolver = new Resolver();
    resolver.setIsoCountryCode("CH");
    resolver.setRdsPiCode("D479");

    List<Result> resultList = resolver.resolveGCC();
    Result result = resultList.get(0);

    System.out.println("GCC: " + result.gcc); // de0
} catch (ResolutionException e) {
    e.printStackTrace();
}
```

Unlike the Kotlin facade, the raw resolver signals failure with exceptions: `IllegalArgumentException`
from the setters for malformed input, `IllegalStateException` from `resolveGCC()` when the required
combination of values has not been set, and `ResolutionException` when the lookup finds no match.

> **Threading note.** The country lookup tables and pre-compiled regexes are built exactly once, in a
> thread-safe static initialiser. Each resolution allocates its own short-lived `Resolver`, so
> per-call state is never shared across threads — use a fresh `Resolver` per resolution rather than
> sharing one instance. `RadioDnsResolver` already follows this rule for you.

### Data Sources

Country ID and ECC data obtained from ETSI TS 101 756 (2009) and IEC:62106/Ed2 (2009).
ISO Country Codes and adjacent countries data obtained from Wikipedia under the Creative Commons
Attribution-ShareAlike License. Both are bundled as `src/main/resources/countries.csv`.

Certain countries listed as adjacent to others have been removed from the CSV where deemed too
distant to realistically have a chance of receiving a broadcast over the border. These countries are
listed below:

| Country            | Adjacent Country Removed     |
|--------------------|------------------------------|
| Albania            | Montenegro                   |
| Algeria            | Italy                        |
| Australia          | New Zealand                  |
| Bahamas            | Cuba                         |
| Bahamas            | Haiti                        |
| Bahamas            | Turks and Caicos Islands     |
| Barbados           | France                       |
| Brazil             | France                       |
| Cayman Islands     | Colombia                     |
| Cayman Islands     | Honduras                     |
| China              | Taiwan                       |
| China              | South Korea                  |
| Colombia           | Dominican Republic           |
| Colombia           | Jamaica                      |
| Colombia           | Peru                         |
| Colombia           | Cayman Islands               |
| Cuba               | Bahamas                      |
| Cuba               | Mexico                       |
| Cuba               | United States                |
| Dominican Republic | Venezuela                    |
| Honduras           | Cayman Islands               |
| India              | Thailand                     |
| India              | Maldives                     |
| India              | Indonesia                    |
| Indonesia          | Thailand                     |
| Indonesia          | India                        |
| Indonesia          | Vietnam                      |
| Indonesia          | Philippines                  |
| Iran               | Bahrain                      |
| Italy              | Malta                        |
| Italy              | Montenegro                   |
| Japan              | North Korea                  |
| Japan              | Taiwan                       |
| Libya              | Malta                        |
| Mexico             | Cuba                         |
| Mexico             | Honduras                     |
| Mozambique         | France                       |
| New Caledonia      | Australia                    |
| New Caledonia      | Fiji                         |
| New Zealand        | Australia                    |
| New Zealand        | Tonga                        |
| New Zealand        | Fiji                         |
| Nicaragua          | Colombia                     |
| Norway             | Faroe Islands                |
| Philippines        | China                        |
| Russia             | Japan                        |
| Russia             | North Korea                  |
| Russia             | Turkey                       |
| Spain              | Western Sahara               |
| Sudan              | Saudi Arabia                 |
| Sweden             | Latvia                       |
| Turkmenistan       | Azerbaijan                   |
| United Kingdom     | Faroe Islands                |
| United Kingdom     | Norway                       |
| United States      | Bahamas                      |
| Venezuela          | Montserrat                   |
| Venezuela          | Dominican Republic           |
| Venezuela          | Saint Kitts and Nevis        |
| Venezuela          | France                       |
| Venezuela          | United States Virgin Islands |

Also of note are countries with no assigned broadcast country ID or Extended Country Code but which
instead inherit them from another country. In these cases the country with country ID & ECC has been
added as an adjacent to enable a successful lookup (e.g. Jersey uses the UK's broadcast country ID and
ECC and so GB has been added as an adjacent of JE).

### Licence

Licensed under the Apache License, Version 2.0 (the "License").
You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

Original work Copyright (c) 2014 Global Radio UK Limited.
Kotlin fork maintained as part of the RadioPlayer Hybrid project.

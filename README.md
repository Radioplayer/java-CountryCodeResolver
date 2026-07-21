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
Apache-2.0-licensed Java resolver is preserved intact under
`org.radioplayer.hybrid.radio_dns_resolver` (`Resolver`, `Result`, `Country`,
`ResolutionException`).

On top of it this fork adds:

- **A Kotlin coroutine-friendly facade** — `RadioDnsResolver`, the single entry point most callers
  need. It hides the mutable per-call `Resolver` state, runs resolution off the main thread, and
  returns just the GCC as a nullable `String` instead of throwing.
- **Typed bearer URIs** — `RadioDnsUri`, a sealed class that builds and parses the ETSI TS 103 270
  `fm:` and `dab:` bearer URI strings, with validation.
- **A self-contained Gradle build** — the module can be built on its own or mounted as a git
  submodule (see below).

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

### Kotlin API

`RadioDnsResolver` is a stateless `object` and is the recommended entry point. All resolution
functions are `suspend` and return the GCC (lower-cased per ETSI) or `null` when no match is found —
invalid input and "no match" are reported as `null` rather than as exceptions.

```kotlin
import org.radioplayer.hybrid.radio_dns_resolver.api.RadioDnsResolver

// Optional: pay the one-off countries.csv load cost up front, on Dispatchers.IO.
RadioDnsResolver.warmUp()

// FM: ISO country code of the device + the decimal RDS PI code from the hardware.
val fmGcc = RadioDnsResolver.resolveFmGcc(isoCountryCode = "CH", piCode = 0x4479)
// fmGcc == "de0"

// DAB/DAB+: a 4- or 8-char hex Service Identifier.
// Provide an ISO country code or ECC for a 4-char SID; an 8-char SID already embeds the ECC.
val dabGcc = RadioDnsResolver.resolveDabGcc(sid = "c221", isoCountryCode = "GB")
val dabGccSelfContained = RadioDnsResolver.resolveDabGcc(sid = "e1c00098")
```

In the FM example above the radio device has located itself within Switzerland (`CH`), but the first
nibble of the received RDS PI is not Switzerland's Country ID of `4`. The library returns a GCC of
`de0`, having identified the FM broadcast as a German station and assumed the device must be near the
border.

#### Building bearer URIs

`RadioDnsUri` turns a resolved GCC (plus the other broadcast parameters) into a validated,
ETSI-compliant bearer URI string, and parses one back:

```kotlin
import org.radioplayer.hybrid.radio_dns_resolver.api.models.RadioDnsUri

val fm = RadioDnsUri.Fm(gcc = "de0", pi = "4479", frequency = "09580")
fm.uriString                       // "fm:de0.4479.09580"

val dab = RadioDnsUri.Dab(gcc = "ce1", eid = "c185", sid = "c221", scids = "0")
dab.uriString                      // "dab:ce1.c185.c221.0"

val parsed = RadioDnsUri.parse("fm:de0.4479.09580")   // -> RadioDnsUri.Fm
```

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
returned.

```java
try {
    Resolver resolver = new Resolver();
    resolver.setIsoCountryCode("CH");
    resolver.setRdsPiCode("4479");

    List<Result> resultList = resolver.resolveGCC();
    Result result = resultList.get(0);

    System.out.println("GCC: " + result.gcc);
} catch (ResolutionException e) {
    e.printStackTrace();
}
```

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

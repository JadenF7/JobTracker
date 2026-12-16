# Location audit

A read-only look at where postings say they are, done before the location resolver (PR 29) is written. The code lives in `src/test/java/com/jobtracker/locations/report`.

## Run it

```bash
./mvnw -q test -Dtest=LocationReport -DlocationReport=audit
```

It reads active postings and companies in one read-only transaction (`REPEATABLE READ`, so both queries see the same snapshot) and closes it. Then it fetches each active board once from the public job board APIs the app already uses, pausing 300 ms between boards. A board that times out gets one retry. A full run takes about six minutes. The output goes to `target/location-report/`:

| File | What it holds |
|---|---|
| `summary.md` | Coverage by provider, US state or nationwide, why postings have no country, remote scope, workplace types, the most common formats |
| `shapes.csv` | Every location format, such as `CITY, STATE` or `REMOTE, COUNTRY`, with counts and an example |
| `no-country.csv` | Location strings with no resolved country |
| `us-no-state.csv` | US postings with no state |
| `city-candidates.csv` | Unrecognized words in postings with no country. Most are cities, but not all: review it before building a city table |
| `disagreements.csv` | Postings where the text and the provider name different countries, with the board |
| `unmatched.csv` | Stored postings missing from the live provider data, and whether their board failed |

| Property | Default | Meaning |
|---|---|---|
| `locationReport.providers` | `true` | `false` skips the live fetch and reports on the text alone |
| `locationReport.url` | `jdbc:postgresql://localhost:5433/jobtracker` | Database to read |
| `locationReport.user` | `jobtracker` | Database user |
| `LOCATION_REPORT_PASSWORD` (env) | `jobtracker` | Database password |

### How to read the numbers

- The text side comes from a rough probe, `LocationText`, not from the resolver.
  - It knows US states, country names and aliases, Canadian provinces, a few Indian states, regions and placeholders such as "N/A".
  - It knows nothing about cities: any other word becomes a city candidate.
- **Signal** means some source names a country.
- **Resolved** applies the source order planned for PR 29:
  - Lever and Ashby: provider fields first.
  - Greenhouse: text first.
  - A two-letter code that is both a US state and a country follows the provider when the provider names a foreign country.
- **Remote scope** puts each remote posting in exactly one bucket. A test checks that the buckets add up to the remote total. A posting counts as **nationwide** only if it is remote, its text names a country and nothing narrower, and it has no restriction words ("select locations", "only"). A country known only from provider data is never nationwide.
- These numbers measure coverage, not correctness. A resolver can reach high coverage by assigning wrong places, which is why the gate below includes a hand-checked sample.

## What it found (16 December 2026)

32,262 active postings from 171 boards, using 3,381 distinct location strings. The live fetch matched 98.8% of them and no board failed. The other 373 are listed in `unmatched.csv`: they may have closed since the last sync, been unlisted, or have no provider metadata (for example a Greenhouse job with no office).

| | Country in text | Country resolved | US state in text | US state resolved |
|---|---|---|---|---|
| All | 80.9% | 98.3% | 74.9% | 89.9% |
| Greenhouse (24,093) | 86.7% | 98.4% | 81.4% | 89.5% |
| Lever (2,960) | 91.9% | 99.8% | 95.5% | 95.7% |
| Ashby (5,209) | 47.5% | 97.1% | 34.5% | 88.6% |

1. **Provider data is worth ingesting.** It lifts resolved country from 81% to 98%.
   - Ashby gains most. Its text is often a bare city ("San Francisco"), but nearly every job has a structured address with country and region.
   - Ashby's `secondaryLocations` list places the text never mentions, on 28.4% of its jobs.
   - Lever sends an ISO `country` and `allLocations`.
   - The real Ashby boards checked send secondary addresses nested under `postalAddress`, as primary addresses are. Ashby's documentation shows them flat, so the parser accepts both.
2. **Greenhouse offices can't be trusted over the text.** They are groupings each company makes up. Coinbase, for example, files "Remote - Canada" jobs under an office named "US - Remote Zone 1 (Job Requisitions Only)". Most of the 459 text-and-provider disagreements come from Greenhouse.
3. **Some two-letter codes are both a US state and a country.** DE, IN, CA and others: "Munich (DE)" reads as Delaware. 59 disagreements are this case, and Lever's `country` settles them.
4. **537 postings (1.7%) have no resolved country.** 406 of them have only a city candidate.
   - Of the 50 most common candidates, 35 are real cities (Dublin, London, Bengaluru, Tel Aviv, Mexico City…).
   - The other 15 are country codes the probe doesn't read (IE, GB, MX, NZ), multi-city strings ("Sydney or Melbourne") and placeholders ("All locations").
   - So a city table of about 40 entries plus a few more country codes covers most of the gap.
5. **95.4% of US postings have a state or are explicitly nationwide.** Of 23,253 resolved US postings:

   | | Postings | Share of US |
   |---|---|---|
   | Has a state | 20,893 | 89.9% |
   | Remote, text names only the US | 1,290 | 5.5% |
   | City but no state ("Chicago, United States") | 713 | 3.1% |
   | Not remote, country only ("United States") | 215 | 0.9% |
   | Remote, US only from provider data | 114 | 0.5% |
   | Remote, restricted ("Select locations") | 51 | 0.2% |

   The 713 city-but-no-state postings are what a city table can fix. The last three rows stay without a state by design.
6. **Remote is usually scoped.** Of 4,911 remote postings:

   | Scope | Postings | Share |
   |---|---|---|
   | Nationwide | 2,264 | 46.1% |
   | State | 1,644 | 33.5% |
   | City | 640 | 13.0% |
   | Provider country only | 152 | 3.1% |
   | Restricted | 97 | 2.0% |
   | Worldwide | 56 | 1.1% |
   | Region | 47 | 1.0% |
   | Unknown | 11 | 0.2% |

7. **The boolean loses hybrid.** Lever and Ashby mark 2,964 jobs hybrid, and "Hybrid" is in the text of 636 postings. Greenhouse sends no workplace type, so its workplace comes from the text or stays unknown.
8. **Multi-location matters.** 9.6% of postings list several places in the text, and providers list more places than the text for 12.4%.

## Decisions for PR 29

| Question | Decision |
|---|---|
| Shape of the data | One record per place, keeping its country, region, city, raw text and source together: `ResolvedLocation(countryCode, regionCode, city, rawLocation, source)`, with `source` one of provider address, provider country, office, text or city table. Never merge places into separate country and state sets, so a filter match can always say which place matched and why |
| Which source wins? | Lever and Ashby: provider fields first, text fills gaps. Greenhouse: text first, offices only when the text names no country |
| Ambiguous two-letter codes (DE, IN, CA…) | A provider country breaks the tie. Without one, a code after a US city or on its own means the state |
| Extra places | Ashby `secondaryLocations` and Lever `allLocations` each become a row |
| Workplace type | Lever and Ashby `workplaceType`, else "remote", "hybrid" or "on-site" in the text, else `UNKNOWN` |
| Remote scope | Store it per posting with the same buckets as the audit. Only `NATIONWIDE` and `WORLDWIDE` match "include nationwide remote" |
| Bare cities | A table of about 40 cities, built from a reviewed `city-candidates.csv`, plus the missing country codes. No geocoding service |
| Production code | Write the resolver fresh in `src/main`, using these findings. The probe is not promoted as it is |

## Gate after Milestone B

Measured with the real resolver on a fresh snapshot:

- **Country:** at least 97% of active postings resolve to a country (98.3% with today's probe).
- **State:** at least 95% of US postings have a state or are explicitly nationwide (95.4% today, before a city table fixes the 713 city-but-no-state postings).
- **Unknown remote:** at most 1% of remote postings have unknown scope (0.2% today).
- **Correctness:** a random sample of 200 postings, checked by hand: at least 95% have the right country, and every US posting with a state has the right state.
- **Wrong nationwide:** none of the checked postings is marked nationwide when its text restricts it, and no posting is nationwide on provider data alone.
- **Multi-location:** every place a provider lists is stored as its own row.

## PR 29: the resolver and its coverage

`com.jobtracker.locations.LocationResolver` turns a posting's location text plus what its job board sends into one
row per place in `job_posting_locations` (country, region, city, raw text, source), a `workplace_type`, and a
`remote_scope` for remote jobs. Lever and Ashby data come first; Greenhouse text comes first and its office tree
fills in only when the text names no country. A sync rewrites a posting's rows only when its resolution changes,
and on startup `LocationBackfill` resolves older rows from their text; the next sync adds the board data.
Bump `LocationResolver.VERSION` whenever the rules change so existing rows are resolved again.

Measure stored results against the gate (read-only):

```
./mvnw -q test -Dtest=LocationReport -DlocationReport=coverage
```

It writes `target/location-report/coverage.md` and `hand-check.csv`, a seeded sample of 200 postings with blank
`country_ok`, `state_ok` and `nationwide_ok` columns for a person to fill in.

Latest run, on a copy of the 2026-12-16 data after one sync: country 99.4%, US state or explicitly nationwide 97.3%,
remote with unknown scope 0.5%. All three coverage checks pass. Of 5,246 postings that list several places, 92.1%
have every place resolved; `location-partial.csv` lists what the rest leave out (mostly street addresses, company
names and Lucid's numeric region codes). The hand check is still to do.

Coverage is not correctness: a posting placed in the wrong state still counts as covered. The review of the first
sample found Washington, D.C. read as Washington state, "Remote - Canada: Select locations" placed in the US through
Greenhouse offices, and multi-city postings losing cities missing from the table. All three are fixed and tested, but
only the hand check measures how many such errors remain.

Two behaviours to know:

- When Greenhouse's office request fails, a posting whose text names no place keeps the places it already has,
  instead of losing them until the next good sync.
- A remote segment that names only a country ("Remote, US") makes the posting nationwide even when another segment
  names an office city.

That run's report, sample and unresolved list are committed as `location-coverage.md`, `location-hand-check.csv` and `location-partial.csv`.

# Location coverage

Stored resolutions for 32183 active postings.

## Gate after Milestone B

| Check | Now | Needs | Result |
|---|---|---|---|
| Postings with a country | 99.4% | ≥ 97.0% | pass |
| US postings with a state or explicitly nationwide | 97.3% | ≥ 95.0% | pass |
| Remote postings with unknown scope | 0.5% | ≤ 1.0% | pass |

Of 5246 postings that list several places, 4830 (92.1%) have every place resolved; 416 leave at least one out. `partial-locations.csv` counts the names left out.

Correctness is checked by hand in `hand-check.csv`.

## By provider

| Provider | Postings | With a country | US with a state or nationwide | Several places |
|---|---|---|---|---|
| GREENHOUSE | 24015 | 99.6% | 97.1% | 13.1% |
| LEVER | 2958 | 99.9% | 98.6% | 6.0% |
| ASHBY | 5210 | 98.2% | 97.7% | 30.5% |

## Workplace

| | Postings | Share |
|---|---|---|
| HYBRID | 3635 | 11.3% |
| ON_SITE | 2596 | 8.1% |
| REMOTE | 4827 | 15.0% |
| UNKNOWN | 21125 | 65.6% |

## Remote scope (remote postings)

| | Postings | Share |
|---|---|---|
| CITY | 1292 | 26.8% |
| NATIONWIDE | 2699 | 55.9% |
| PROVIDER_COUNTRY_ONLY | 274 | 5.7% |
| REGION | 43 | 0.9% |
| RESTRICTED | 96 | 2.0% |
| STATE | 342 | 7.1% |
| UNKNOWN | 26 | 0.5% |
| WORLDWIDE | 55 | 1.1% |

## Where each stored place came from

| | Places | Share |
|---|---|---|
| CITY_TABLE | 3804 | 9.0% |
| OFFICE | 1401 | 3.3% |
| PROVIDER_ADDRESS | 7852 | 18.6% |
| PROVIDER_COUNTRY | 51 | 0.1% |
| PROVIDER_LIST | 3150 | 7.5% |
| TEXT | 25948 | 61.5% |

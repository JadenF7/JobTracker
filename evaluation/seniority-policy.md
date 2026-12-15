# Seniority policy

Released as classifier version 2. Cases are pinned in `src/test/resources/labels/seniority-cases.csv`.

A posting gets one seniority value: the lowest level it accepts, read from the title. `SeniorityResolver` applies the
steps below in order and stops at the first one that matches. `TitleClassifier.explain` names the step that decided.

| Step | Rule | Example | Result |
|---|---|---|---|
| 1 | `INTERNSHIP`: intern, internship, co-op, student | Software Engineer Intern, Senior Platform | Intern |
| 2 | `WORD_RANGE`: two level words joined by `/`, `+`, `&`, to, or, and. The lower one wins | Senior/Staff Software Engineer | Senior |
| | | Intermediate to Staff Engineer | Mid |
| | `BROAD_RANGE`: a word range from Entry to Senior or above | Senior/Junior Software Engineer | Not stated |
| 3 | `EXPLICIT_WORD`: level words anywhere in the title. The highest one wins | Senior Software Engineer I | Senior |
| | | Senior ML Engineer - PhD Early Career | Senior |
| 4 | `LADDER_RANGE`: two ladder numbers right after a job noun. The lower one wins | Software Engineer I/II | Entry |
| 5 | `LADDER_NUMBER`: one ladder number right after a job noun | Software Engineer-II | Mid |
| 6 | `NONE` | Member of Technical Staff | Not stated |

## Why this order

- **Explicit words beat ladder numbers.** Companies like Samsara, Braze and Snowflake use "Senior Software Engineer I"
  and "Principal Software Engineer II". The number is a step inside the level the word names. Reading the number put
  senior jobs in new-grad feeds, which is the worst error this product can make.
- **Word ranges come before single words.** "Senior/Staff" is one posting open to two levels, not two conflicting
  signals, so it needs its own rule. "Senior Staff" with no separator is a single Staff+ level.
- **The lower end of a range wins.** With one value per posting, some users always miss out. Under-labeling costs a
  senior user one posting; over-labeling hides it from the junior users the product is built for.
- **The highest single word wins.** When two level words appear outside a range, the extra one is usually team or
  program context, as in "Senior Machine Learning Engineer - PhD Early Career".
- **A range from Entry to Senior or above is Not stated.** It says almost nothing about the level, and there is no
  "review" value in the data model. The posting still reaches users who include postings with no stated level.

## Words and patterns

- **Entry:** new grad, graduate, early career, entry level, junior, jr, associate … engineer
- **Mid:** mid level, intermediate (and bare "mid" inside a range)
- **Senior:** senior, sr, lead (not "lead generation" or "lead to cash")
- **Staff+:** staff, principal, distinguished, technical fellow
- **Job nouns for ladder numbers:** engineer, scientist, developer, analyst, representative, programmer, sde, sdet,
  swe, each optionally followed by "in test". Ladder numbers are I, II, III, 1, 2, 3, separated from the noun by a
  space, hyphen or opening parenthesis. I → Entry, II → Mid, III → Senior.
- **Numbers that are not ladder steps** are rejected when what follows shows another meaning: years or months
  ("Software Engineer 3-5 Years Experience", "1 Year Contract"), a version ("2.0") or "I/O". A rejected match is
  skipped as a whole, so "2-3 Years" can't fall back to reading "2" alone.

All level words live in one list in `SeniorityResolver`. Ranges and single words use the same list, so a word added
there works in both. A few words differ by context on purpose: bare "mid" and "associate" count only inside a range.

## Deliberately not stated

- **"Member of … Staff"** (Technical, Product, Data, Engineering) is a title, not a Staff+ level. Its seniority comes
  from any other words: "Senior Member of Technical Staff" is Senior.
- **"Fellow"** on its own is usually a fellowship program. Only "Technical Fellow" is Staff+.
- **Manager ladders** ("Engineering Manager II") are a company's management ladder, not an individual contributor
  level. Manager is not a job noun for ladder numbers.
- **Ladder numbers above III** (IV, 4, L5, P3) depend on the company. Company-specific ladders are left for later.
- **Numbers that aren't ladder steps:** "Storage I/O", "AI/Infrastructure", "2027", "3D".

## Known limits

- One value per posting. Ranges lose information until postings can hold several levels.
- The title is still read as a whole, so a level word in a team name counts. Occupation detection (the next PR) will
  narrow this.

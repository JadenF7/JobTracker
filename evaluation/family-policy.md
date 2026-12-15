# Role family policy

Released as classifier version 3. Cases are pinned in `src/test/resources/labels/family-cases.csv`.

A posting gets one role family, read from the title. Version 2 matched family words anywhere in the title, so the team
name could decide the family: "Technical Recruiter, Software Engineering" was Software. Version 3 first finds the
occupation (the job itself) and lets the team name refine it, never replace it.

## Steps

1. **Normalize.** `TitleNormalizer` applies NFKC, turns every dash into `-`, splits glued words ("BackendEngineer"),
   lowercases, collapses spaces and expands abbreviations (SWE, SW Eng, Software Dev).
2. **Find the occupation.** `OccupationFinder` splits the title into segments at commas, `|`, `:`, `;`, brackets and
   spaced dashes. In the first segment that has a head noun, the occupation is the last head noun before a phrase
   boundary such as "to", "for" or "of". The words before it are modifiers and the words after it are the complement.
   For "executive assistant to head of engineering" the occupation is "executive assistant", not "head of".
3. **Decide by kind.** `FamilyResolver` uses the occupation's kind, in the order below. `SpecialtyMatcher` holds the
   specialty, software and hardware vocabularies and returns the words it matched. `TitleClassifier.explain` names the
   rule that decided and quotes those words, for example `family SOFTWARE by SOFTWARE_SPECIALTY "backend"`.

| Kind | Head nouns | Rule | Result |
|---|---|---|---|
| Non-tech | recruiter, coordinator, designer, advocate, strategist, specialist, assistant, writer, architect, … | `NON_TECH_OCCUPATION` | Other |
| Management | manager, mgr, director, head of, VP, CTO | `MANAGEMENT` | Engineering management when the managed domain is engineering or software |
| | | `HARDWARE_SPECIALTY` | Other for hardware, manufacturing, quality and other non-software engineering |
| | | `NON_TECH_SPECIALTY` | Other for product, program or marketing managers, and any title about recruiting, HR or sourcing |
| Trainee | intern, internship, co-op, apprentice | `SPECIALTY`, `SOFTWARE_SPECIALTY` | The family of the program's subject; Other for art, design, business and other non-tech programs |
| Staff member | member of … staff | `SOFTWARE_TITLE`, `SPECIALTY` | Technical staff is Software, data science staff is Data, design or product staff is Other |
| Engineer, developer, programmer, scientist, researcher, software titles (MTS, SDE, SDET) | | `SPECIALTY` | AI/ML, Data, Infrastructure or Security when the occupation names one |
| | | `SOFTWARE_TITLE`, `SOFTWARE_SPECIALTY` | Software for software titles and specialties (backend, iOS, kernel, C++, test automation, …) unless a strong hardware word is present |
| | | `HARDWARE_SPECIALTY` | Other for hardware engineers |
| | | `GENERIC_ENGINEER` | Software for a bare "Engineer" with only level words, unless the rest of the title, including "for …" or "in …", points at hardware |
| | | `TEAM` | The team's family when the occupation is vague and the team names a specialty, as in "Model Engineer, RL" or "Systems Engineer - Developer Tooling" |
| Lead | lead, leader, tech lead | `NON_TECH_SPECIALTY` | Other when the lead's own words name a business function ("Machine Learning Recruiting Lead") |
| | | `SPECIALTY`, `SOFTWARE_SPECIALTY` | Otherwise only a tech lead, or a lead of a software engineering team, joins a family |
| Analyst | analyst | `SPECIALTY` | Data or Security only; "Financial Analyst, AI" is Other |
| None found | | `TITLE_SIGNAL` | A specialty or "software engineering" anywhere in the title, else `NO_OCCUPATION` (Other) |

Before any of these, phrases such as "data center", "developer relations" and "physical security" make the posting
Other (`EXCLUDED_PHRASE`), and sales, solutions, support and similar engineers are Other (`NON_TECH_SPECIALTY`).

## Why this design

- **The job outranks the team.** A recruiter for engineers is a recruiter. Reading the occupation first fixes that
  whole class of error, where v2 needed a growing list of exceptions.
- **Two strengths of team evidence.** An established software occupation changes family only on strong team evidence.
  A vague occupation ("Systems Engineer", "Product Engineer") may take its family from the team's broader specialty
  vocabulary.
- **A team only refines a software title, with v1's own words.** "Software Engineer, Data Engineering" stays Software:
  "data engineering" names the team, not the job. The team changes the family only when it names an occupation from
  another family, like "Security Engineer" or "Machine Learning". Version 1 used the same test, so these postings keep
  their labels.
- **A second job noun needs to be a real alternate job.** "Member of Technical Staff (Cybersecurity Solutions
  Architect)" is Other because the parenthesis names another occupation. "Member of Technical Staff, Agent Code" stays
  Software: "agent" there names a product, not a job.
- **Hardware words come in two strengths.** Electrical, mechanical, propulsion and similar words always mean hardware.
  Test, power, mission and similar words only do when no software specialty is present, so "Backend Test Engineer" is
  Software and "Electrical Test Engineer" is Other.
- **Non-tech vetoes apply to the occupation, not the whole title.** A global "recruiting" veto would wrongly make
  "Software Engineer, Recruiting Platform" Other.
- **Engineering management is about who is managed.** A manager of a security engineering team is Engineering
  management. A manager of mechanical engineering, or of recruiting for engineering, is Other.
- **Security needs a second look.** "Security" also names compliance, risk, audit and physical security work. For
  analysts, managers and leads those words veto Security. For engineers only a narrower list does, because a security
  risk engineer is usually still an engineer.
- **Bare "AI" is weak evidence.** "AI Automation Investment Analyst" and "AI Strategy Intern" are not AI/ML jobs.
  "AI" counts only next to an engineering occupation or in phrases like "AI research" or "applied AI".

## Known gaps

- Fellowship programs with no occupation ("Anthropic Fellows Program, AI Safety & Security") are Other.
- Production engineering is Engineering management or Software whether the company means software operations or
  factory work.

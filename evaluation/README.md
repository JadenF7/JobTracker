# Classifier evaluation

Tools for checking a classifier change before it ships. They live in `src/test/java/com/jobtracker/labels/report`
and only read from the database: the connection is opened read-only at the `REPEATABLE READ` isolation level, so every query sees the same snapshot.

The rules themselves are described in [family-policy.md](family-policy.md) and [seniority-policy.md](seniority-policy.md).

## Compare stored labels with the current classifier

```bash
./mvnw -q test -Dtest=LabelReport -DlabelReport=compare
```

This writes `target/label-report/summary.md` and `target/label-report/changes.csv`. `mvn clean` deletes them, and that's fine because they're regenerated on every run.

- The baseline is the labels already stored in the database, not a frozen v1 classifier. If the stored rows come from more than one classifier version, the summary shows a warning.
- **Keep the baseline clean.** Starting the app with a new `CLASSIFIER_VERSION` runs the startup backfill, which relabels every older row. Run the comparison before you start the app on a branch with a version bump, or point the app at a disposable copy of the database. Syncs also relabel the postings they touch.
- Each row of `changes.csv` has a `reason` column naming the rule that set each label and the words it matched, from `TitleClassifier.explain`.
- **Audit** counts suspicious labels on every posting, whether its labels changed or not. It shows how many are resolved and how many are introduced, so a run with no flagged changes doesn't mean there are no errors.
- **Flags** mark changes that are worth reviewing. A flag does not mean the new label is wrong.
- **Search impact** runs the standard searches plus every saved search against the stored labels and the new ones. It doesn't simulate alerts: watermarks, digests, email caps and closed postings are all ignored. `SearchMatchingParityTest` keeps its matching in step with `AlertMatcher`.

## Draw a held-out sample to label

```bash
./mvnw -q test -Dtest=LabelReport -DlabelReport=sample
```

| Property | Default | Meaning |
|---|---|---|
| `labelReport.mode` | `DIVERSE_TITLES` | `DIVERSE_TITLES` allows at most `perCompany` postings per company and one per normalized title. `RANDOM_POSTINGS` is a plain random sample of active postings |
| `labelReport.size` | `600` | Number of postings. The run fails if fewer qualify |
| `labelReport.perCompany` | `5` | Only used by `DIVERSE_TITLES` |
| `labelReport.seed` | `20261214` | The same seed and the same data give the same sample |
| `labelReport.url` | `jdbc:postgresql://localhost:5433/jobtracker` | Database to read |
| `labelReport.user` | `jobtracker` | Database user |
| `LABEL_REPORT_PASSWORD` (env) | `jobtracker` | Database password. It's an environment variable so it stays out of shell history |

The sample is written to `evaluation/labels/heldout-<mode>-to-label.csv`, together with an `.info.txt` file that records how it was drawn. Neither file is ever overwritten: to draw again, delete or rename them first.

- `RANDOM_POSTINGS` estimates accuracy across all active postings.
- `DIVERSE_TITLES` favors variety instead, so its accuracy can't be reported as production accuracy.

Titles that have already shaped the rules are excluded in both modes. These are the titles in the fixtures under `src/test/resources/labels` and in `evaluation/labels/development-titles.txt` (the audit findings and the classifier test cases). This means the sample measures how well the classifier handles titles it hasn't been tuned on. When you study a new title while working on the rules, add it to `development-titles.txt`.

Fill in `role_family` and `seniority` without looking at what the classifier says. Don't change rules to fix a held-out example: when a held-out case reveals a bug, add a similar title to the regression tests instead.

The CSVs contain job titles exactly as the job boards published them. If you open one in a spreadsheet, import it as text so that a title starting with `=`, `+`, `-` or `@` isn't treated as a formula.

## Keeping held-out data independent

`DevelopmentTitles` collects every title used while building the classifier: `titles.csv`, `seniority-cases.csv`, `family-cases.csv` and `development-titles.txt`. The sampler excludes them, and `HeldOutIndependenceTest` fails if any `heldout-*.csv` shares a normalized title with them. Add new test cases to one of those files rather than inline in a test, so the check sees them.

If a held-out title exposes a bug, write a different development example of the same problem instead of copying the held-out title, and note the finding. If a held-out row has to leave the sample, record why in its `.info.txt`.

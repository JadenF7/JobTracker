# Classifier evaluation

Tools for checking a classifier change before it ships. They live in `src/test/java/com/jobtracker/labels/report`
and only read from the database: the connection is opened read-only at the `REPEATABLE READ` isolation level, so every query sees the same snapshot.

The rules themselves are described in [family-policy.md](family-policy.md) and [seniority-policy.md](seniority-policy.md).

The location audit, which sizes location formats before the resolver is built, is described in [location-audit.md](location-audit.md).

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

## Score the classifier on labeled held-out rows

```bash
./mvnw -q test -Dtest=LabelReport -DlabelReport=score
```

This classifies the titles in the held-out CSV and compares them with your labels. It doesn't need the database. It writes `target/label-report/score.md` and `target/label-report/score-misses.csv`.

- `labelReport.file` picks another CSV. The default is `evaluation/labels/heldout-diverse-titles-to-label.csv`.
- Labels are enum names such as `AI_ML` or `NOT_STATED`, in any case, with spaces or underscores. Rows with both labels blank are skipped, so you can score a partly labeled file. A row with only one label, or an unknown value, fails the run.
- The report gives accuracy with a 95% Wilson interval, precision and recall for each family, both confusion tables, and the errors users would notice: non-engineering postings shown, engineering postings hidden, experienced postings shown as early career, and early-career postings missed.
- The file is checked before scoring: a repeated `posting_id`, a non-numeric id, a short row, or labels on a row with no title all fail the run with the file and line.
- "Shown" and "hidden" follow the feed: a posting labeled Other never appears, whatever its seniority, so an engineering internship predicted as Other counts as a missed early-career posting.
- Put a `label_source:` line in the sample's `.info.txt` saying who labeled it. The report prints it next to the accuracy table. A labeler who also wrote the rules is not independent of them.

## Check the reference labels with a second labeler

```bash
./mvnw -q test -Dtest=LabelReport -DlabelReport=agreement
```

This compares a second set of labels with the reference labels: by default `spot-check-60-to-label.csv` against the held-out CSV. `labelReport.file` and `labelReport.reference` pick other files. Rows are joined on `posting_id`, and the run fails if a company or title differs. Each label is compared only where both files have it, so a spot check may leave labels blank. It writes `agreement.md` and `agreement-disagreements.csv`. This measures how far the reference labels can be trusted, not how accurate the classifier is.

## Changing a reference label

Reference labels are versioned, so a score can always be reproduced.

1. Never edit a label silently. Put a disagreement in `heldout-diverse-titles-disputes.csv` with its source, and leave the label as it is.
2. Settle it against `family-policy.md` or `seniority-policy.md`. If the policy decides it, write that down as the resolution. If the policy is unclear, decide the policy first.
3. When a label does change, add a row to `heldout-diverse-titles-label-changes.csv`: the new `labels_version`, the posting, the old and new value, the reason, and whether it was changed after seeing a score. Bump `labels_version` in the `.info.txt`.
4. Fix classifier misses with new development examples, never by changing a reference label to match the classifier.

## Keeping held-out data independent

`DevelopmentTitles` collects every title used while building the classifier: `titles.csv`, `seniority-cases.csv`, `family-cases.csv` and `development-titles.txt`. The sampler excludes them, and `HeldOutIndependenceTest` fails if any `heldout-*.csv` shares a normalized title with them. Add new test cases to one of those files rather than inline in a test, so the check sees them.

If a held-out title exposes a bug, write a different development example of the same problem instead of copying the held-out title, and note the finding. If a held-out row has to leave the sample, record why in its `.info.txt`.

# Research note: an out-of-sample backtest of Constructed score v2 (2026-11-17)

The [v2 prototype](constructed-v2-prototype.md) compared rankings in sample: every
method was fitted on the window it was judged on, so it could say how much v2 moves the
ranking but not whether the move is an improvement. This note asks the question a
ranking has to answer for a reader: **does a card's grade say anything about results that
had not happened yet, and does v2 say more than v1?**

The tool is [`scripts/backtest_constructed_v2.py`](../../../scripts/backtest_constructed_v2.py),
tested by `analytics/tests/test_backtest_constructed_v2.py`. Nothing here registers a
method.

```bash
python scripts/backtest_constructed_v2.py analytics/data/local/score-runs --out report.md --json numbers.json
python scripts/backtest_constructed_v2.py analytics/data/local/score-runs --check-v1
```

`--check-v1` recomputes v1 over each run's whole window. It reproduces the published
`constructed-score` exactly in all 15 cohorts with a deck list (Spearman 1.0000,
largest score gap 0.000, top 50 identical), so the comparisons below test the methods
and not the reimplementation.

## Design

**Data.** The newest `card-usage-v8` run file of each cohort. Each deck carries its event,
and each event its date, so a cohort can be cut at any date without the database.

**Splits.** Cutoffs fall on quarter starts. A method is fitted on every event dated
before the cutoff, using an expanding window as the published runs do. It is judged on
the events of the next three months. A cutoff is used only when it has at least 200
training decks and 100 test decks. Six cohorts qualify: EDH (3 cutoffs), Legacy (4),
Pauper (4), Premodern (4), Modern (2) and Vintage (1). The other nine never have
enough decks on both sides of any cutoff (the largest, 7pt Highlander, has 265 decks
in all) and are not backtested.

**Methods**, each refitted from scratch at every cutoff:

| id | what it is |
| --- | --- |
| `v1` | `constructed-score-v1` in its published configuration: 60 games, 20 decks, weights 60/25/15 |
| `v1-fitted` | the same blend with both priors fitted per cohort (beta-binomial maximum likelihood), and a component dropped when the fit runs to its bound ("no between-card variance"): the prototype's recommendation 1 |
| `v1-capped` | the fitted priors without that gate: a fit at its bound is capped at 1,000 games or decks and the component is kept |
| `v2` | the prototype's v2: fitted, gated priors plus the shrunk within-archetype delta, weights 35/25/25/15 |
| `v2-nc` | v2 with commander cards left out of the within component, the prototype's proposed fix (commander formats only) |

`v1-capped` was added after the first full run, when that run showed what the gate
costs in small cohorts (below). Its cap of 1,000 is the largest prior at which any
cohort's held-out likelihood peaked in that run. Choosing it after seeing the data is
a degree of freedom, and its results should be read with that in mind.

**What is predicted.** For each card in the training population, the test window gives:

- its **later field delta**: the later win rate of the decks that play it, minus the
  later field rate;
- its **later within-archetype delta**: the prototype's leave-one-out contrast, computed
  on the test decks alone. In each archetype with later decks both with and without the
  card, it is the rate gap weighted by `n_with · n_without / (n_with + n_without)`. It
  is the question v2 claims to answer: whether a deck does better with the card than
  the same archetype does without it.

**Metrics.**

- *Ranking.* Spearman correlation of the training score with each later delta. The
  field correlation uses cards with at least 30 later games; the within correlation
  uses cards with at least 20 effective games of later contrast. Also reported: the
  pooled later delta of each method's top 50 (the A grades), and later results by
  score decile, which serves as a calibration table for a percentile score.
- *Components as predictions.* Each shrunk statistic is a forecast of the later window,
  so it can be scored with a proper scoring rule. The held-out log-likelihood gain per
  1,000 later games compares predicting `later field rate + shrunk delta` with
  predicting the later field rate for every card. It is binomial for win rate and
  top-cut rate, and Gaussian with variance `f(1-f)/w` for the within delta. Below 0
  means the component predicts worse than knowing nothing about the card. The
  calibration slope regresses the later delta on the predicted one, weighted by later
  games: 1 is calibrated, below 1 means too little shrinkage. The win-rate prior is
  also scored over a grid from 5 to 3,000 games, which locates the out-of-sample
  optimum directly.
- *Stability.* Spearman correlation, and the share of the top 50 in common, between a
  method's training ranking and the same method fitted on the test window alone.

**Uncertainty.** A cluster bootstrap over test events (200 resamples), paired across
methods. Each cutoff's training fit is held fixed, so the intervals say how sure the
later data make us about *these* rankings. The spread across cutoffs shows how much the
rankings move with the training data. Two choices follow from what went wrong with the
naive version:

- Resampling the *training* events as well biased the comparison. A duplicated event
  reads to the beta-binomial fit as independent evidence, which moves the fitted
  priors. In the first full run several point estimates fell outside their own
  percentile intervals.
- A resampled test window is noisier than the real one, which pulls every correlation
  with it toward 0. In EDH, where intervals are narrow, this put some points outside
  the percentile interval again. The bootstrap is therefore used only for the
  standard error: an interval is the point estimate ± 1.96 standard errors, and
  "probability above 0" is the matching normal tail.

Stability needs a refit on the test window, which has the same problem, so it is
reported as a point estimate only. Pooled figures are means over a cohort's cutoffs.
Their bootstrap draws average the cutoffs' independent resamples index by index.

**Leakage guards** (pinned by `test_nothing_after_the_cutoff_reaches_the_training_fit`,
which rewrites every later deck's record, cards, archetype and top cut and checks that
the training fit and every training score are bit-for-bit unchanged):

- the field rates, the scored population, the fitted priors, the archetype totals behind
  the contrast, the share denominators and the commander flags all come from the
  training decks;
- a card first seen after the cutoff has no training score and is not evaluated: a
  ranking cannot rank what it has not seen;
- test outcomes come from the test window only, and the later field rate is the
  baseline every card shares. Using it removes field drift and gives no card an
  advantage;
- two things computed over the whole run are static facts, not outcomes: the
  population rule (no basic lands) and the canonical spelling of a commander-named
  archetype;
- `--gap-days` can embargo days after the cutoff. It is 0 here: events are single
  days, and the remaining link across the cutoff is the same players entering
  consecutive events, which correlates outcomes but does not leak them.

## Results

Every table, per cohort and per cutoff, is in
[`constructed-v2-backtest-report.md`](constructed-v2-backtest-report.md) (3-month
horizon, 200 resamples, seed 20261117). Below, ρ is the Spearman correlation and
intervals are 95%.

### The rankings

Change in correlation with the **later field delta**, the question the Constructed score
asks. Each figure is the mean over cutoffs of the method's ρ minus v1's:

| format (cutoffs) | v1's own ρ | v1-fitted − v1 | v1-capped − v1 | v2 − v1 |
| --- | ---: | ---: | ---: | ---: |
| EDH (3) | +0.560 | **+0.011** [+0.007, +0.015] | **+0.011** [+0.007, +0.015] | **−0.045** [−0.050, −0.039] |
| Legacy (4) | +0.166 | −0.012 [−0.027, +0.002] | −0.011 [−0.025, +0.003] | −0.011 [−0.037, +0.016] |
| Pauper (4) | +0.288 | +0.027 [+0.001, +0.054] | −0.002 [−0.010, +0.007] | −0.015 [−0.046, +0.016] |
| Premodern (4) | +0.209 | **−0.118** [−0.218, −0.019] | −0.010 [−0.020, +0.000] | **−0.122** [−0.222, −0.023] |
| Modern (2) | +0.056 | +0.007 [−0.054, +0.069] | −0.007 [−0.051, +0.038] | −0.020 [−0.079, +0.040] |
| Vintage (1) | +0.261 | **−0.442** [−0.833, −0.052] | **−0.034** [−0.066, −0.002] | −0.202 [−0.527, +0.123] |

Change in correlation with the **later within-archetype delta**, the question v2 was
built for:

| format | v1's own ρ | v1-fitted − v1 | v2 − v1 | v2-nc − v2 |
| --- | ---: | ---: | ---: | ---: |
| EDH | +0.251 | +0.005 [+0.003, +0.008] | **+0.028** [+0.022, +0.033] | −0.004 [−0.005, −0.003] |
| Legacy | +0.122 | −0.017 [−0.039, +0.004] | −0.019 [−0.046, +0.008] | |
| Pauper | +0.011 | +0.013 [−0.012, +0.038] | +0.008 [−0.027, +0.043] | |
| Premodern | +0.051 | +0.095 [−0.040, +0.231] | +0.093 [−0.043, +0.228] | |
| Modern | −0.306 | −0.086 [−0.150, −0.022] | −0.057 [−0.168, +0.054] | |
| Vintage | +0.020 | −0.197 [−0.563, +0.170] | −0.022 [−0.143, +0.099] | |

Four findings.

- **Every ranking carries real information about later results**, and v1 carries as
  much as any of the alternatives. In EDH the top-graded decile's decks did 1.0 point
  better than the later field and the bottom decile's 7.5 points worse, under every
  method. In the 60-card formats v1's ρ with the later field delta is 0.17 to 0.29
  (Modern's two thin cutoffs, 0.06, are the exception).
- **v2 does not beat v1 at v1's question in any cohort**, and loses significantly in
  EDH (−0.045) and Premodern (−0.122). Its top 50 in EDH did 0.27 points worse later
  [−0.55, 0.00]. What v2 does in EDH is what it was designed to do: it predicts a
  card's later *contribution within its archetype* better (+0.028, and its top 50 had
  a later within delta 0.19 points higher). It answers a different question, and
  answers it better only in the one cohort with the volume to measure contributions.
  Leaving commanders out of the within component (`v2-nc`) changes nothing that
  matters (+0.003 field, −0.004 within).
- **The no-variance gate is harmful.** It is why v1-fitted and v2 collapse in Premodern
  and Vintage. With 236 to 623 training decks, Premodern's win-rate fit ran to its bound
  in three of four cutoffs, and so did Vintage's at its single cutoff. The gate then
  dropped the win-rate component, and the ranking fell back to share and top-cut. Yet
  the prior grid (below) shows that in exactly those windows a finite prior of 200 to
  400 games predicts better than the field. The fit's bound means "binomial noise
  explains the spread", not "the spread has no signal", which is what the gate
  assumed. The beta-binomial likelihood treats a deck's 40 cards as 40 independent
  records, so the fit is overconfident. With the gate removed, v1-capped never loses
  more than 0.034.
- **Fitted priors improve the ranking only in EDH.** There the gain is small but holds
  at every cutoff and on every metric: +0.011 field, +0.005 within, and a top 50 that
  shares 23% with the later window's instead of 15%. In the 60-card formats the capped
  fit is a tie or slightly worse (−0.002 to −0.034). The 6-month horizon (below) gives
  the same signs.

### The components as forecasts

Held-out log-likelihood gain per 1,000 later games of the shrunk win rate over
predicting the later field rate (positive = the card's history helps), and the
calibration slope:

| format | gain, 60 games | gain, capped fit | capped − 60 | slope, 60 games | slope, capped fit | best prior on the grid |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| EDH | +1.04 | +1.06 | +0.02 [−0.00, +0.05] | 0.92 | 0.86 | 20 to 40 |
| Legacy | **−0.73** | −0.03 | **+0.70** [+0.24, +1.16] | 0.25 | 0.67 | 1,000 |
| Pauper | +0.67 | +0.81 | +0.15 [−0.09, +0.38] | 0.66 | 0.90 | 100 to 200 |
| Premodern | −0.02 | +0.22 | +0.24 [−0.31, +0.78] | 0.50 | 1.68 | 200 to 400 |
| Modern | −0.51 | −0.05 | +0.46 [−0.77, +1.68] | 0.38 | 0.58 | 1,000 |
| Vintage | +0.25 | +0.27 | +0.02 [−1.53, +1.57] | 0.63 | 3.11 | 200 |

- **60 games is the wrong prior for every 60-card format**, as the prototype said, and
  now out of sample. Its slopes of 0.25 to 0.66 mean the shrunk deltas published as
  `win_rate_delta` overstate later differences by a factor of 1.5 to 4. In Legacy and
  Modern a 60-game estimate predicts *worse* than assuming every card plays at the
  field rate. The out-of-sample optimum is 100 to 1,000 games, which matches the
  fitted values when the fit does not hit its bound. EDH is the exception: its optimum
  of 20 to 40 games is close to both 60 and the fitted 22 to 28.
- **Better estimates do not make a better ranking here.** The Constructed score is a
  percentile of a percentile blend, so only the order of the shrunk deltas reaches the
  grade. In the 60-card formats the order under 60 games ranks later results as well
  as the order under 1,000 does, even though its magnitudes are badly overconfident.
  The fitted prior fixes the numbers a reader sees, not the grade.
- **Top-cut conversion**, scored the same way: with 20 decks the held-out gain is
  negative in Legacy (−3.9), Pauper (−7.6), Premodern (−2.9) and Modern (−15.0), all
  with intervals that include 0. It is positive in EDH (+0.73 [+0.51, +0.96]). As a
  *ranking*, though, top-cut lift alone correlates with the later field delta at +0.15
  in Legacy, +0.16 in Premodern, +0.34 in Vintage and +0.38 in EDH. So the in-sample
  "no card-level signal" verdict was too strong. The component is poorly calibrated in
  60-card formats but not empty, and dropping it does not help.
- **The within-archetype delta must be shrunk**: unshrunk, its held-out gain is −5.7 to
  −9.6 in every 60-card cohort, and +0.07 (slope 0.53) in EDH. With the fitted
  shrinkage it is calibrated in EDH (gain +0.50 [+0.41, +0.58], slope 0.93) and near 0
  elsewhere. On its own it is EDH's
  best predictor of later within deltas (ρ 0.32, against 0.26 for the field delta).

### Robustness: a 6-month horizon

The five 60-card cohorts were rerun with 6-month test windows, which gives Modern and
Vintage more cutoffs (4 and 2). Change in field ρ against v1: v1-capped −0.003 to
−0.045, never positive. v1-fitted is −0.145 in Premodern and −0.456 in Vintage, with
Pauper +0.035 [+0.014, +0.057] the one gain. v2 is −0.009 to −0.253, Pauper +0.008.
The prior grid peaks at 100 to 1,000 games as before. Nothing reverses.

### Limits of this backtest

- **Six cohorts, 18 cutoffs, about 15 months of data.** The 60-card cohorts' test
  windows hold 125 to 1,457 decks, so most of their differences are within noise. Only
  EDH (21,000 to 23,000 test decks per quarter) measures differences of 0.01 in ρ. The
  nine smaller cohorts, including every other commander format, could not be tested at
  all.
- **Intervals are conditional on the training windows.** The training data's own
  sampling variability shows only as dispersion across cutoffs. The cutoffs also share
  training data (expanding windows), so they are not independent replications.
- **The cap of 1,000 was chosen after the first run**, from the same data (see Design).
- **Later outcomes are standings-based**, with the mirror-match and selection biases
  [document 8](../08-limitations-and-future-work.md) lists. A card's later delta is
  the same kind of quantity v1 ranks on, which favours methods built on it. The later
  within delta favours v2 in the same way. Both targets are reported for that reason.

## Recommendation

**Do not adopt v2 as the Constructed score, in any format.** It never predicts later
deck results better than v1, and it is significantly worse in EDH and Premodern. Its one
real gain, a better forecast of a card's within-archetype contribution in EDH, answers a
different question, and it should be built to answer that question on its own terms
(point 3).

Narrower changes the evidence supports:

1. **Drop the no-variance gate.** Prototype recommendations 1 and 3 (drop a component,
   or the letter grade, when its fit finds no variance) are refuted out of sample. The
   gate removed components with predictive signal and produced the largest losses in
   this study. A fit at its bound should be read as "shrink hard", never as "remove".
2. **Fitted priors: adopt for EDH, not yet elsewhere.** In EDH the fitted priors (no gate
   is needed: no EDH fit hits its bound) improve the ranking slightly but consistently,
   and calibrate the top-cut estimate better. In the 60-card formats they make the
   ranking no better, but they make the published `win_rate_delta` and `top_cut_lift`
   inputs honest. A later step could keep v1's ranking and publish the inputs under a
   fitted, capped prior. That changes what readers see as magnitudes without changing a
   grade, and it is the change most clearly supported in those formats.
3. **The within-archetype delta becomes its own method, not part of the Constructed
   blend.** In EDH it is a calibrated, out-of-sample signal of a card's marginal
   contribution, which no current method measures. Registered as a separate grading
   (for example a "contribution score") for commander formats with enough decks, it
   would not cost the Constructed score its predictive power. Whether commanders are
   left out makes no measurable difference, so the choice can follow the design
   argument in the prototype note: leave them out, because the commander page already
   ranks them.
4. **Rerun this backtest as data accumulate**, before extending any change to another
   format. The script takes any run directory, and a cohort qualifies once it has 200
   training and 100 test decks around a quarter boundary.

### What this would change in the method registry

None of this is registered; this is the shape of the change if points 2 and 3 go ahead.

- **The registry has one configuration per method for every cohort.**
  `SCORE_METHODS` holds a single `ConstructedMethod()`, and batch scoring runs it on
  every format. "Fitted priors for EDH only" cannot be expressed without either a
  format check inside the method (a bolt-on) or a registry that resolves a method's
  configuration per cohort. The second is the clean route: a small configuration
  resolver keyed on the cohort's rules (for example `players_per_game` or the format
  name), whose output, the version and `config_hash`, is already recorded per run.
  It is a structural change to `registry.py` and the scoring entry point, and it
  should land before any per-format method version.
- **`ConstructedConfig`** gains a prior *mode* (fixed games, or fitted with a cap,
  default 1,000) for both components, and a new version label
  (`constructed-score-v2` for the fitted configuration). The fitted strengths depend
  on the data, so the run must publish them: in the method's run-level inputs, next to
  the `config_hash` that names the mode and cap.
- **The fit belongs in the shared toolkit** (`scoring/base.py` or a new
  `scoring/priors.py`), with the recovered-strength checks from the prototype and the
  vectorised tests here as unit tests. [Document 3](../03-statistical-toolkit.md) gets
  the procedure, and [document 5](../05-score-methods.md) the new configuration.
  Signature and Hidden gem use the same hand-set priors and should be backtested the
  same way before they follow.
- **A contribution method** needs per-(card, archetype) records in `ScoringInput`, a new
  feature pipeline version (`CardFeatures.within_archetype_delta` with its effective
  games as support), and its own entry in `SCORE_METHODS` with commander-format
  eligibility. The shared method contract tests then cover it as for any method.
- **The Overall grade** combines `constructed-score`, so a new EDH configuration moves
  every card's Overall grade. The Overall run's identity already hashes its component
  runs, so the change would be visible and versioned.

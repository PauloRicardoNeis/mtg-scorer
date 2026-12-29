# Constructed score v2: temporal backtest

Horizon 3 months, gap 0 days, at least 200 training and 100 test decks per cutoff; 200 event-cluster bootstrap replicates, seed 20261117.

Differences in Spearman correlation with later results, mean over cutoffs:

| format | cutoffs | field ρ, v1-fitted − v1 | field ρ, v1-capped − v1 | field ρ, v2 − v1 | within ρ, v2 − v1 | within ρ, v2-nc − v2 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| EDH | 3 | +0.011 [+0.007, +0.015] | +0.011 [+0.007, +0.015] | -0.045 [-0.050, -0.039] | +0.028 [+0.022, +0.033] | -0.004 [-0.005, -0.003] |
| Legacy | 4 | -0.012 [-0.027, +0.002] | -0.011 [-0.025, +0.003] | -0.011 [-0.037, +0.016] | -0.019 [-0.046, +0.008] | n/a |
| Pauper | 4 | +0.027 [+0.001, +0.054] | -0.002 [-0.010, +0.007] | -0.015 [-0.046, +0.016] | +0.008 [-0.027, +0.043] | n/a |
| Premodern | 4 | -0.118 [-0.218, -0.019] | -0.010 [-0.020, +0.000] | -0.122 [-0.222, -0.023] | +0.093 [-0.043, +0.228] | n/a |
| Modern | 2 | +0.007 [-0.054, +0.069] | -0.007 [-0.051, +0.038] | -0.020 [-0.079, +0.040] | -0.057 [-0.168, +0.054] | n/a |
| Vintage | 1 | -0.442 [-0.833, -0.052] | -0.034 [-0.066, -0.002] | -0.202 [-0.527, +0.123] | -0.022 [-0.143, +0.099] | +0.000 [+0.000, +0.000] |
| 7pt Highlander | 0 | n/a | n/a | n/a | n/a | n/a |
| Pauper EDH | 0 | n/a | n/a | n/a | n/a | n/a |
| Canadian Highlander | 0 | n/a | n/a | n/a | n/a | n/a |
| Standard | 0 | n/a | n/a | n/a | n/a | n/a |
| Duel Commander | 0 | n/a | n/a | n/a | n/a | n/a |
| Casual EDH | 0 | n/a | n/a | n/a | n/a | n/a |
| Old School 93/94 | 0 | n/a | n/a | n/a | n/a | n/a |
| Tiny Leaders | 0 | n/a | n/a | n/a | n/a | n/a |
| Sealed | 0 | n/a | n/a | n/a | n/a | n/a |

## EDH (2025-10-01 to 2026-10-01)

Run file `scores-cb76b10fae7ed728a89996aae8910adb3fe72eb9378a4f0f3c24545bff4f748b.json`; 3,258 events, 83,339 decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2026-01-01 | 2026-01-01 to 2026-04-01 | 16,543 | 22,775 | 28 | 90 | 555 | 557 |
| 2026-04-01 | 2026-04-01 to 2026-07-01 | 39,318 | 22,404 | 22 | 76 | 488 | 481 |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 61,722 | 21,617 | 22 | 57 | 517 | 516 |

Ranking metrics, mean over 3 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype | v2, commanders out of the within delta |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.560 [+0.534, +0.586] | +0.571 [+0.544, +0.598] | +0.571 [+0.544, +0.598] | +0.515 [+0.491, +0.540] | +0.518 [+0.494, +0.542] |
| Spearman with the later within-archetype delta | +0.251 [+0.227, +0.275] | +0.256 [+0.232, +0.281] | +0.256 [+0.232, +0.281] | +0.279 [+0.256, +0.302] | +0.275 [+0.252, +0.298] |
| later field delta of the top 50, points | +2.88 [+2.54, +3.23] | +2.83 [+2.52, +3.14] | +2.83 [+2.52, +3.14] | +2.61 [+2.42, +2.80] | +2.70 [+2.51, +2.89] |
| later within-archetype delta of the top 50, points | +2.28 [+1.92, +2.64] | +2.19 [+1.86, +2.53] | +2.19 [+1.86, +2.53] | +2.47 [+2.22, +2.72] | +2.38 [+2.13, +2.64] |
| Spearman with the same method fitted on the later window* | +0.396 | +0.361 | +0.361 | +0.315 | +0.317 |
| share of the top 50 also in the later window's* | +0.15 | +0.23 | +0.23 | +0.18 | +0.20 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted | v2-nc − v2 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.011 [+0.007, +0.015] (1.00) | +0.011 [+0.007, +0.015] (1.00) | +0.000 [+0.000, +0.000] (0.00) | -0.045 [-0.050, -0.039] (0.00) | -0.056 [-0.061, -0.050] (0.00) | +0.003 [+0.002, +0.003] (1.00) |
| Spearman with the later within-archetype delta | +0.005 [+0.003, +0.008] (1.00) | +0.005 [+0.003, +0.008] (1.00) | +0.000 [+0.000, +0.000] (0.00) | +0.028 [+0.022, +0.033] (1.00) | +0.022 [+0.017, +0.028] (1.00) | -0.004 [-0.005, -0.003] (0.00) |
| later field delta of the top 50, points | -0.06 [-0.17, +0.06] (0.16) | -0.06 [-0.17, +0.06] (0.16) | +0.00 [+0.00, +0.00] (0.00) | -0.27 [-0.55, +0.00] (0.03) | -0.21 [-0.46, +0.03] (0.04) | +0.09 [+0.05, +0.13] (1.00) |
| later within-archetype delta of the top 50, points | -0.09 [-0.26, +0.08] (0.16) | -0.09 [-0.26, +0.08] (0.16) | +0.00 [+0.00, +0.00] (0.00) | +0.19 [-0.06, +0.44] (0.93) | +0.28 [+0.06, +0.50] (0.99) | -0.09 [-0.15, -0.02] (0.01) |
| Spearman with the same method fitted on the later window* | -0.035 | -0.035 | +0.000 | -0.081 | -0.046 | +0.002 |
| share of the top 50 also in the later window's* | +0.09 | +0.09 | +0.00 | +0.03 | -0.05 | +0.02 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.581 [+0.553, +0.609] | +0.256 [+0.229, +0.282] |
| field delta, fitted | +0.591 [+0.561, +0.620] | +0.257 [+0.230, +0.284] |
| share | +0.287 [+0.262, +0.312] | +0.081 [+0.057, +0.104] |
| top-cut lift, 20 decks | +0.377 [+0.357, +0.397] | +0.190 [+0.169, +0.210] |
| within delta, fitted | +0.328 [+0.311, +0.346] | +0.320 [+0.296, +0.344] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | +1.039 [+0.893, +1.186] | +1.064 [+0.893, +1.234] | +0.024 [-0.003, +0.052] | +1.064 [+0.893, +1.234] | +0.024 [-0.003, +0.052] |
| win rate: calibration slope | +0.921 [+0.867, +0.975] | +0.855 [+0.804, +0.906] | -0.066 [-0.072, -0.061] | +0.855 [+0.804, +0.906] | -0.066 [-0.072, -0.061] |
| top-cut rate: log-likelihood gain | +0.733 [+0.510, +0.956] | +0.813 [+0.633, +0.994] | +0.081 [+0.026, +0.135] | +0.813 [+0.633, +0.994] | +0.081 [+0.026, +0.135] |
| top-cut rate: calibration slope | +0.703 [+0.642, +0.764] | +0.817 [+0.747, +0.888] | +0.114 [+0.099, +0.129] | +0.817 [+0.747, +0.888] | +0.114 [+0.099, +0.129] |

| within-archetype delta | unshrunk | fitted shrinkage | fitted, no commanders |
| --- | ---: | ---: | ---: |
| log-likelihood gain | +0.066 [-0.070, +0.203] | +0.496 [+0.414, +0.579] | +0.507 [+0.423, +0.591] |
| calibration slope | +0.529 [+0.486, +0.573] | +0.926 [+0.857, +0.995] | +0.931 [+0.862, +1.001] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | +0.960 | +1.029 | +1.062 | +1.058 | +1.039 | +1.000 | +0.922 | +0.826 | +0.686 | +0.522 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype | v2, commanders out of the within delta |
| --- | ---: | ---: | ---: | ---: | ---: |
| 90-100 | +1.00 / +0.80 | +1.02 / +0.84 | +1.02 / +0.84 | +1.05 / +1.12 | +1.06 / +1.09 |
| 80-90 | -0.39 / -0.33 | -0.14 / +0.14 | -0.14 / +0.14 | +0.12 / -0.10 | +0.05 / -0.06 |
| 70-80 | -1.31 / -0.43 | -0.90 / -0.61 | -0.90 / -0.61 | -0.86 / -0.24 | -0.85 / -0.22 |
| 60-70 | -1.59 / -0.42 | -1.73 / -0.37 | -1.73 / -0.37 | -1.33 / -0.71 | -1.34 / -0.69 |
| 50-60 | -2.17 / -0.53 | -2.82 / -1.00 | -2.82 / -1.00 | -1.84 / -1.34 | -1.87 / -1.34 |
| 40-50 | -2.73 / -0.81 | -3.56 / -1.12 | -3.56 / -1.12 | -2.26 / -1.20 | -2.32 / -1.19 |
| 30-40 | -3.57 / -1.12 | -4.55 / -1.42 | -4.55 / -1.42 | -3.21 / -1.41 | -3.23 / -1.42 |
| 20-30 | -4.47 / -1.52 | -5.62 / -1.99 | -5.62 / -1.99 | -4.09 / -1.83 | -4.13 / -1.85 |
| 10-20 | -5.21 / -1.76 | -6.64 / -2.22 | -6.64 / -2.22 | -5.28 / -2.07 | -5.32 / -2.04 |
| 0-10 | -7.53 / -2.61 | -8.63 / -2.97 | -8.63 / -2.97 | -7.26 / -2.78 | -7.32 / -2.80 |

_321 s._

## Legacy (2024-01-01 to 2026-10-01)

Run file `scores-e435df9c5ad4b6a744385293b31f65dc5cf304ba5ad442b882c5bb6f86ff4e17.json`; 110 events, 2,936 decks.
Cutoffs without enough data: 2025-07-01: 15 training and 550 test decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2025-10-01 | 2025-10-01 to 2026-01-01 | 565 | 190 | 276 | 64 | dropped | dropped |
| 2026-01-01 | 2026-01-01 to 2026-04-01 | 755 | 208 | 626 | 114 | dropped | dropped |
| 2026-04-01 | 2026-04-01 to 2026-07-01 | 963 | 516 | 4,738 | 557 | dropped | dropped |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 1,479 | 1,457 | 1,393 | 193 | 866 | 866 |

Ranking metrics, mean over 4 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.166 [+0.059, +0.273] | +0.154 [+0.052, +0.255] | +0.155 [+0.053, +0.256] | +0.155 [+0.055, +0.255] |
| Spearman with the later within-archetype delta | +0.122 [+0.021, +0.223] | +0.105 [+0.005, +0.205] | +0.104 [+0.004, +0.204] | +0.103 [+0.001, +0.205] |
| later field delta of the top 50, points | +1.48 [-0.36, +3.32] | +0.87 [-0.35, +2.08] | +0.98 [-0.23, +2.20] | +0.96 [-0.16, +2.07] |
| later within-archetype delta of the top 50, points | +1.22 [-2.00, +4.43] | +1.38 [-1.25, +4.01] | +1.57 [-1.08, +4.21] | +1.63 [-1.49, +4.75] |
| Spearman with the same method fitted on the later window* | +0.184 | +0.195 | +0.161 | +0.216 |
| share of the top 50 also in the later window's* | +0.15 | +0.30 | +0.23 | +0.26 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | -0.012 [-0.027, +0.002] (0.05) | -0.011 [-0.025, +0.003] (0.06) | +0.001 [-0.000, +0.002] (0.94) | -0.011 [-0.037, +0.016] (0.21) | +0.001 [-0.015, +0.018] (0.57) |
| Spearman with the later within-archetype delta | -0.017 [-0.039, +0.004] (0.06) | -0.018 [-0.040, +0.004] (0.05) | -0.001 [-0.002, +0.001] (0.25) | -0.019 [-0.046, +0.008] (0.08) | -0.001 [-0.013, +0.010] (0.40) |
| later field delta of the top 50, points | -0.61 [-1.84, +0.61] (0.16) | -0.50 [-1.70, +0.70] (0.21) | +0.12 [+0.04, +0.19] (1.00) | -0.52 [-1.90, +0.85] (0.23) | +0.09 [-0.23, +0.41] (0.71) |
| later within-archetype delta of the top 50, points | +0.16 [-2.59, +2.91] (0.55) | +0.35 [-2.40, +3.10] (0.60) | +0.19 [+0.00, +0.37] (0.98) | +0.42 [-2.64, +3.47] (0.61) | +0.26 [-0.96, +1.47] (0.66) |
| Spearman with the same method fitted on the later window* | +0.011 | -0.023 | -0.034 | +0.032 | +0.021 |
| share of the top 50 also in the later window's* | +0.14 | +0.07 | -0.07 | +0.11 | -0.04 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.144 [+0.026, +0.261] | +0.119 [+0.020, +0.217] |
| field delta, fitted | +0.136 [+0.021, +0.250] | +0.123 [+0.026, +0.220] |
| share | +0.167 [+0.091, +0.243] | +0.066 [-0.038, +0.170] |
| top-cut lift, 20 decks | +0.152 [+0.037, +0.267] | +0.050 [-0.045, +0.145] |
| within delta, fitted | +0.071 [-0.057, +0.199] | +0.126 [+0.016, +0.235] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | -0.734 [-1.450, -0.018] | -0.059 [-0.332, +0.214] | +0.675 [+0.202, +1.148] | -0.032 [-0.309, +0.245] | +0.702 [+0.243, +1.161] |
| win rate: calibration slope | +0.251 [+0.017, +0.485] | +1.400 [+0.345, +2.455] | +1.149 [+0.266, +2.032] | +0.669 [+0.064, +1.274] | +0.418 [+0.029, +0.806] |
| top-cut rate: log-likelihood gain | -3.949 [-13.015, +5.116] | +0.820 [-2.753, +4.392] | +4.769 [-1.953, +11.491] | +0.820 [-2.753, +4.392] | +4.769 [-1.953, +11.491] |
| top-cut rate: calibration slope | +0.309 [+0.093, +0.524] | +1.323 [+0.650, +1.995] | +1.014 [+0.514, +1.513] | +1.323 [+0.650, +1.995] | +1.014 [+0.514, +1.513] |

| within-archetype delta | unshrunk | fitted shrinkage |
| --- | ---: | ---: |
| log-likelihood gain | -5.659 [-7.934, -3.385] | +0.030 [-0.035, +0.094] |
| calibration slope | +0.054 [-0.113, +0.222] | +0.986 [-0.075, +2.047] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | -2.964 | -2.221 | -1.564 | -1.007 | -0.734 | -0.450 | -0.173 | -0.015 | +0.057 | +0.048 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| 90-100 | +1.77 / +1.78 | +1.17 / +1.26 | +1.20 / +1.41 | +1.06 / +1.04 |
| 80-90 | +0.61 / +0.33 | +0.96 / +0.63 | +0.86 / +0.11 | +1.03 / +0.92 |
| 70-80 | +0.55 / +0.12 | -0.43 / -0.54 | -0.28 / -0.08 | +0.25 / -0.04 |
| 60-70 | +0.05 / -0.09 | +0.42 / -0.63 | +0.40 / -0.59 | +0.53 / -0.09 |
| 50-60 | -0.70 / -0.25 | -1.50 / -1.41 | -0.92 / -1.42 | -0.35 / -0.90 |
| 40-50 | -0.68 / -1.16 | +0.02 / -0.50 | +0.16 / +0.35 | -0.34 / +0.41 |
| 30-40 | -1.41 / -1.38 | -0.75 / -0.30 | -1.02 / -1.05 | -2.00 / -2.81 |
| 20-30 | -1.22 / +0.08 | -1.47 / -1.41 | -1.54 / -1.53 | -0.16 / +1.30 |
| 10-20 | -0.31 / +0.10 | -0.03 / +0.61 | -0.16 / +0.46 | -0.93 / +0.14 |
| 0-10 | -2.68 / -1.16 | -1.22 / -0.51 | -1.22 / -0.50 | -1.48 / -0.82 |

_5 s._

## Pauper (2024-01-01 to 2026-10-01)

Run file `scores-4166a28f35e289d787ac4b6d411572d558b6c7ddce897c1aa0624ae9c8b20ec0.json`; 97 events, 2,448 decks.
Cutoffs without enough data: 2025-07-01: 54 training and 274 test decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2025-10-01 | 2025-10-01 to 2026-01-01 | 328 | 333 | 144 | dropped | dropped | dropped |
| 2026-01-01 | 2026-01-01 to 2026-04-01 | 661 | 248 | 186 | 26 | 771 | 771 |
| 2026-04-01 | 2026-04-01 to 2026-07-01 | 909 | 688 | 222 | dropped | 768 | 768 |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 1,597 | 851 | 118 | dropped | 263 | 263 |

Ranking metrics, mean over 4 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.288 [+0.204, +0.373] | +0.316 [+0.228, +0.403] | +0.287 [+0.201, +0.372] | +0.273 [+0.188, +0.359] |
| Spearman with the later within-archetype delta | +0.011 [-0.100, +0.122] | +0.024 [-0.087, +0.136] | +0.018 [-0.095, +0.130] | +0.019 [-0.097, +0.135] |
| later field delta of the top 50, points | +2.41 [+1.11, +3.70] | +2.68 [+1.63, +3.74] | +1.99 [+0.92, +3.06] | +1.82 [+0.91, +2.74] |
| later within-archetype delta of the top 50, points | +0.93 [-1.79, +3.64] | +0.77 [-1.64, +3.19] | +1.41 [-1.12, +3.95] | +1.80 [-0.53, +4.13] |
| Spearman with the same method fitted on the later window* | +0.296 | +0.341 | +0.291 | +0.344 |
| share of the top 50 also in the later window's* | +0.15 | +0.29 | +0.21 | +0.26 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.027 [+0.001, +0.054] (0.98) | -0.002 [-0.010, +0.007] (0.35) | -0.029 [-0.053, -0.005] (0.01) | -0.015 [-0.046, +0.016] (0.17) | -0.042 [-0.054, -0.031] (0.00) |
| Spearman with the later within-archetype delta | +0.013 [-0.012, +0.038] (0.85) | +0.007 [-0.003, +0.016] (0.91) | -0.007 [-0.031, +0.018] (0.30) | +0.008 [-0.027, +0.043] (0.68) | -0.005 [-0.028, +0.018] (0.33) |
| later field delta of the top 50, points | +0.27 [-0.54, +1.08] (0.75) | -0.41 [-0.97, +0.14] (0.07) | -0.69 [-1.34, -0.04] (0.02) | -0.59 [-1.45, +0.28] (0.09) | -0.86 [-1.40, -0.32] (0.00) |
| later within-archetype delta of the top 50, points | -0.15 [-1.47, +1.17] (0.41) | +0.49 [-0.51, +1.48] (0.83) | +0.64 [-0.55, +1.83] (0.85) | +0.87 [-1.00, +2.75] (0.82) | +1.03 [-0.20, +2.25] (0.95) |
| Spearman with the same method fitted on the later window* | +0.045 | -0.005 | -0.049 | +0.048 | +0.004 |
| share of the top 50 also in the later window's* | +0.14 | +0.06 | -0.08 | +0.11 | -0.03 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.339 [+0.252, +0.427] | +0.055 [-0.051, +0.161] |
| field delta, fitted | +0.335 [+0.246, +0.424] | +0.047 [-0.059, +0.154] |
| share | -0.020 [-0.116, +0.076] | +0.057 [-0.034, +0.148] |
| top-cut lift, 20 decks | +0.074 [-0.005, +0.154] | -0.056 [-0.156, +0.044] |
| within delta, fitted | +0.035 [-0.047, +0.118] | +0.168 [+0.045, +0.292] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | +0.669 [-0.066, +1.404] | +0.813 [+0.279, +1.348] | +0.145 [-0.094, +0.383] | +0.813 [+0.279, +1.348] | +0.145 [-0.094, +0.383] |
| win rate: calibration slope | +0.663 [+0.491, +0.835] | +0.899 [+0.632, +1.165] | +0.236 [+0.130, +0.341] | +0.899 [+0.632, +1.165] | +0.236 [+0.130, +0.341] |
| top-cut rate: log-likelihood gain | -7.592 [-18.248, +3.064] | -4.061 [-9.987, +1.865] | +3.531 [-4.114, +11.176] | -4.093 [-10.045, +1.858] | +3.498 [-4.018, +11.015] |
| top-cut rate: calibration slope | -0.438 [-0.855, -0.021] | -1.143 [-2.159, -0.127] | -0.159 [-0.305, -0.013] | +0.464 [-7.869, +8.796] | +0.901 [-7.086, +8.889] |

| within-archetype delta | unshrunk | fitted shrinkage |
| --- | ---: | ---: |
| log-likelihood gain | -8.468 [-11.345, -5.591] | +0.138 [-0.223, +0.498] |
| calibration slope | +0.066 [-0.098, +0.229] | +1.783 [-0.495, +4.060] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | -2.225 | -0.998 | -0.092 | +0.475 | +0.669 | +0.794 | +0.799 | +0.679 | +0.443 | +0.207 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| 90-100 | +2.21 / +0.71 | +2.17 / +0.90 | +1.91 / +1.19 | +1.70 / +0.79 |
| 80-90 | +1.03 / +0.37 | +0.72 / +1.15 | +1.29 / -0.10 | +1.25 / +1.29 |
| 70-80 | +0.87 / +1.78 | +0.88 / +0.70 | +0.87 / +1.46 | +0.66 / +0.21 |
| 60-70 | +0.16 / +0.46 | +0.47 / -0.31 | +0.22 / +0.56 | +0.41 / -0.10 |
| 50-60 | -0.39 / -0.91 | +0.34 / +0.45 | +0.11 / -0.56 | -0.06 / +1.13 |
| 40-50 | -0.82 / -0.25 | -2.15 / -0.29 | -1.68 / +0.03 | -0.81 / +0.72 |
| 30-40 | -1.60 / -1.21 | -1.48 / +0.27 | -0.83 / -0.88 | -1.54 / +0.22 |
| 20-30 | -2.49 / -1.45 | -1.72 / -1.38 | -3.19 / -3.86 | -2.54 / -2.19 |
| 10-20 | -2.72 / +0.00 | -2.37 / -1.91 | -1.61 / -0.87 | -4.45 / -3.38 |
| 0-10 | -5.97 / -4.87 | -5.59 / -5.20 | -3.71 / -1.61 | -4.79 / -5.94 |

_4 s._

## Premodern (2024-01-01 to 2026-10-01)

Run file `scores-92ae1549191ea67f35f361b1e8f7483507b6069e7e66e950701a1290e3959ce2.json`; 63 events, 1,598 decks.
Cutoffs without enough data: 2025-07-01: 39 training and 197 test decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2025-10-01 | 2025-10-01 to 2026-01-01 | 236 | 175 | dropped | dropped | dropped | dropped |
| 2026-01-01 | 2026-01-01 to 2026-04-01 | 411 | 212 | dropped | dropped | dropped | dropped |
| 2026-04-01 | 2026-04-01 to 2026-07-01 | 623 | 455 | dropped | 5,739 | dropped | dropped |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 1,078 | 520 | 525 | dropped | 10,284 | 10,284 |

Ranking metrics, mean over 4 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.209 [+0.096, +0.321] | +0.090 [-0.009, +0.190] | +0.199 [+0.086, +0.311] | +0.086 [-0.013, +0.186] |
| Spearman with the later within-archetype delta | +0.051 [-0.102, +0.204] | +0.147 [+0.026, +0.267] | +0.089 [-0.058, +0.235] | +0.144 [+0.021, +0.267] |
| later field delta of the top 50, points | +1.73 [+0.51, +2.95] | +0.96 [+0.26, +1.66] | +1.45 [+0.51, +2.39] | +0.96 [+0.27, +1.65] |
| later within-archetype delta of the top 50, points | +1.02 [-2.54, +4.59] | +0.13 [-2.26, +2.51] | +1.70 [-1.20, +4.60] | +0.20 [-2.22, +2.63] |
| Spearman with the same method fitted on the later window* | +0.253 | +0.438 | +0.230 | +0.443 |
| share of the top 50 also in the later window's* | +0.30 | +0.55 | +0.35 | +0.55 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | -0.118 [-0.218, -0.019] (0.01) | -0.010 [-0.020, +0.000] (0.03) | +0.108 [+0.010, +0.207] (0.98) | -0.122 [-0.222, -0.023] (0.01) | -0.004 [-0.012, +0.004] (0.16) |
| Spearman with the later within-archetype delta | +0.095 [-0.040, +0.231] (0.92) | +0.037 [+0.009, +0.066] (1.00) | -0.058 [-0.188, +0.073] (0.19) | +0.093 [-0.043, +0.228] (0.91) | -0.003 [-0.012, +0.007] (0.30) |
| later field delta of the top 50, points | -0.77 [-1.93, +0.39] (0.10) | -0.28 [-0.85, +0.29] (0.17) | +0.49 [-0.29, +1.27] (0.89) | -0.76 [-1.92, +0.39] (0.10) | +0.01 [-0.19, +0.20] (0.52) |
| later within-archetype delta of the top 50, points | -0.90 [-3.24, +1.45] (0.23) | +0.67 [-1.02, +2.37] (0.78) | +1.57 [-0.15, +3.29] (0.96) | -0.82 [-3.20, +1.56] (0.25) | +0.08 [-0.30, +0.46] (0.65) |
| Spearman with the same method fitted on the later window* | +0.184 | -0.023 | -0.207 | +0.190 | +0.006 |
| share of the top 50 also in the later window's* | +0.25 | +0.05 | -0.21 | +0.26 | +0.00 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.231 [+0.129, +0.332] | +0.055 [-0.088, +0.198] |
| field delta, fitted | +0.344 [+0.193, +0.495] | +0.278 [+0.145, +0.411] |
| share | -0.043 [-0.136, +0.050] | +0.028 [-0.088, +0.144] |
| top-cut lift, 20 decks | +0.158 [+0.058, +0.259] | +0.082 [-0.063, +0.228] |
| within delta, fitted | +0.119 [-0.004, +0.243] | +0.203 [+0.043, +0.364] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | -0.017 [-0.705, +0.671] | +0.108 [-0.007, +0.223] | +0.124 [-0.527, +0.776] | +0.219 [+0.055, +0.382] | +0.236 [-0.310, +0.781] |
| win rate: calibration slope | +0.501 [+0.230, +0.772] | +1.079 [+0.458, +1.700] | +0.446 [+0.129, +0.764] | +1.684 [+0.221, +3.146] | +1.183 [-0.023, +2.388] |
| top-cut rate: log-likelihood gain | -2.901 [-7.032, +1.229] | +0.006 [-0.011, +0.022] | +2.907 [-1.217, +7.031] | +0.162 [-0.042, +0.367] | +3.064 [-0.909, +7.037] |
| top-cut rate: calibration slope | +0.305 [+0.042, +0.567] | +14.032 [-23.602, +51.666] | +13.779 [-23.291, +50.849] | +3.518 [-1.208, +8.244] | +3.213 [-1.271, +7.698] |

| within-archetype delta | unshrunk | fitted shrinkage |
| --- | ---: | ---: |
| log-likelihood gain | -5.862 [-10.197, -1.526] | +0.008 [-0.001, +0.016] |
| calibration slope | +0.144 [-0.094, +0.381] | +23.361 [-1.217, +47.938] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | -2.147 | -1.342 | -0.686 | -0.213 | -0.017 | +0.153 | +0.265 | +0.272 | +0.198 | +0.097 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| 90-100 | +1.72 / +0.44 | +1.11 / +0.49 | +1.58 / +1.02 | +1.07 / +0.61 |
| 80-90 | +0.59 / +0.82 | +0.25 / +0.40 | +0.23 / -0.43 | +0.29 / +0.40 |
| 70-80 | +0.34 / +1.49 | -0.55 / +0.47 | +0.66 / +2.04 | -0.65 / -0.43 |
| 60-70 | +0.27 / -1.18 | -0.88 / -0.12 | -0.27 / +1.00 | -0.53 / +1.06 |
| 50-60 | -0.75 / -0.83 | -1.10 / +0.55 | -2.19 / -2.03 | -0.92 / +0.79 |
| 40-50 | -2.52 / -1.53 | -3.47 / -1.85 | +0.03 / -1.01 | -2.84 / -2.14 |
| 30-40 | -1.69 / -0.56 | -0.81 / -1.62 | -1.73 / -3.15 | -0.62 / -1.59 |
| 20-30 | -3.04 / -2.38 | -1.39 / -2.76 | -1.84 / -0.55 | -1.90 / -3.35 |
| 10-20 | -3.94 / -1.13 | -2.24 / -0.99 | -2.54 / -1.79 | -2.98 / -2.02 |
| 0-10 | -3.46 / -5.40 | -4.11 / -7.01 | -2.77 / -3.25 | -4.87 / -6.69 |

_3 s._

## Modern (2024-01-01 to 2026-10-01)

Run file `scores-bf52d1e171074e9bcb380ae5d438c767c30c900937ce5a62d40d3bbdd5790d1f.json`; 26 events, 667 decks.
Cutoffs without enough data: 2026-01-01: 413 training and 83 test decks; 2026-04-01: 496 training and 46 test decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2025-10-01 | 2025-10-01 to 2026-01-01 | 259 | 154 | 328 | dropped | 256 | 256 |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 542 | 125 | 234 | 145 | dropped | dropped |

Ranking metrics, mean over 2 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.056 [-0.180, +0.292] | +0.063 [-0.183, +0.310] | +0.050 [-0.167, +0.266] | +0.037 [-0.202, +0.276] |
| Spearman with the later within-archetype delta | -0.306 [-0.770, +0.159] | -0.391 [-0.867, +0.084] | -0.323 [-0.763, +0.117] | -0.362 [-0.817, +0.092] |
| later field delta of the top 50, points | +1.90 [-1.05, +4.84] | +1.77 [-0.74, +4.27] | +1.52 [-0.74, +3.78] | +1.55 [-0.83, +3.92] |
| later within-archetype delta of the top 50, points | -2.60 [-8.42, +3.22] | -3.94 [-9.30, +1.41] | -3.29 [-8.54, +1.96] | -3.78 [-9.04, +1.48] |
| Spearman with the same method fitted on the later window* | +0.257 | +0.292 | +0.230 | +0.326 |
| share of the top 50 also in the later window's* | +0.18 | +0.29 | +0.23 | +0.28 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.007 [-0.054, +0.069] (0.59) | -0.007 [-0.051, +0.038] (0.39) | -0.014 [-0.068, +0.041] (0.31) | -0.020 [-0.079, +0.040] (0.26) | -0.027 [-0.040, -0.014] (0.00) |
| Spearman with the later within-archetype delta | -0.086 [-0.150, -0.022] (0.00) | -0.018 [-0.081, +0.046] (0.29) | +0.068 [-0.031, +0.167] (0.91) | -0.057 [-0.168, +0.054] (0.16) | +0.029 [-0.096, +0.154] (0.67) |
| later field delta of the top 50, points | -0.13 [-1.62, +1.36] (0.43) | -0.38 [-1.73, +0.97] (0.29) | -0.25 [-0.72, +0.22] (0.15) | -0.35 [-1.87, +1.18] (0.33) | -0.22 [-0.42, -0.01] (0.02) |
| later within-archetype delta of the top 50, points | -1.35 [-5.08, +2.39] (0.24) | -0.69 [-4.14, +2.75] (0.35) | +0.65 [-0.97, +2.28] (0.78) | -1.18 [-5.32, +2.97] (0.29) | +0.17 [-1.16, +1.50] (0.60) |
| Spearman with the same method fitted on the later window* | +0.035 | -0.027 | -0.061 | +0.069 | +0.034 |
| share of the top 50 also in the later window's* | +0.11 | +0.05 | -0.06 | +0.10 | -0.01 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.114 [-0.142, +0.370] | -0.346 [-0.827, +0.135] |
| field delta, fitted | +0.085 [-0.167, +0.338] | -0.161 [-0.666, +0.343] |
| share | -0.224 [-0.433, -0.015] | -0.425 [-0.741, -0.108] |
| top-cut lift, 20 decks | -0.044 [-0.238, +0.150] | -0.159 [-0.564, +0.245] |
| within delta, fitted | +0.222 [+0.050, +0.395] | +0.204 [-0.251, +0.660] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | -0.507 [-2.684, +1.670] | -0.050 [-1.024, +0.923] | +0.456 [-0.765, +1.677] | -0.050 [-1.024, +0.923] | +0.456 [-0.765, +1.677] |
| win rate: calibration slope | +0.383 [-0.126, +0.892] | +0.581 [-0.524, +1.685] | +0.198 [-0.410, +0.806] | +0.581 [-0.524, +1.685] | +0.198 [-0.410, +0.806] |
| top-cut rate: log-likelihood gain | -14.964 [-49.295, +19.367] | -3.916 [-8.324, +0.492] | +11.049 [-20.321, +42.418] | -3.724 [-8.143, +0.695] | +11.240 [-20.057, +42.536] |
| top-cut rate: calibration slope | +0.079 [-0.343, +0.501] | -1.885 [-3.637, -0.133] | -1.258 [-2.413, -0.102] | +5.912 [-0.892, +12.717] | +5.833 [-0.655, +12.322] |

| within-archetype delta | unshrunk | fitted shrinkage |
| --- | ---: | ---: |
| log-likelihood gain | -9.624 [-18.664, -0.584] | -0.242 [-1.793, +1.309] |
| calibration slope | +0.018 [-0.430, +0.465] | -0.221 [-4.618, +4.176] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | -1.898 | -1.453 | -1.065 | -0.703 | -0.507 | -0.289 | -0.073 | +0.042 | +0.076 | +0.047 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype |
| --- | ---: | ---: | ---: | ---: |
| 90-100 | +1.57 / -1.85 | +1.90 / -2.50 | +1.49 / -2.37 | +1.68 / -2.46 |
| 80-90 | +0.25 / -2.18 | +1.21 / -1.37 | +0.50 / -1.81 | +1.73 / -0.89 |
| 70-80 | +3.71 / +0.86 | +2.45 / +0.57 | +3.21 / +0.19 | +2.75 / -0.28 |
| 60-70 | +2.25 / +0.60 | +2.06 / +3.36 | +3.41 / +2.23 | +1.03 / +4.95 |
| 50-60 | +0.54 / +7.64 | +1.33 / +7.42 | +1.42 / +7.15 | -0.05 / +5.45 |
| 40-50 | -0.12 / +3.21 | -0.45 / +1.98 | -0.37 / +4.28 | -0.53 / +3.32 |
| 30-40 | -0.23 / -0.66 | -5.32 / -4.52 | -0.91 / -4.25 | -4.32 / -3.03 |
| 20-30 | -1.64 / +0.27 | -1.56 / +6.74 | +0.66 / +4.74 | +0.44 / -0.67 |
| 10-20 | -2.09 / -1.53 | -2.86 / -10.29 | -5.56 / -5.41 | -5.38 / +1.78 |
| 0-10 | -3.13 / +3.49 | -0.22 / +6.88 | -1.54 / +3.35 | +0.34 / +2.16 |

_1 s._

## Vintage (2024-01-01 to 2026-10-01)

Run file `scores-f16f0ef8069bad56c17e87ccc8812bf3b3a9b66e0ad1f2514947d31a9d694afc.json`; 23 events, 429 decks.
Cutoffs without enough data: 2025-10-01: 168 training and 36 test decks; 2026-01-01: 204 training and 33 test decks; 2026-04-01: 237 training and 49 test decks.

| cutoff | test window | training decks | test decks | win prior | top-cut prior | within prior | within prior, no commanders |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2026-07-01 | 2026-07-01 to 2026-10-01 | 286 | 143 | dropped | dropped | 185 | 185 |

Ranking metrics, mean over 1 cutoff(s), with a 95% interval from 200 resamples of the test events (* point estimate only):

| metric | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype | v2, commanders out of the within delta |
| --- | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | +0.261 [-0.066, +0.588] | -0.181 [-0.397, +0.035] | +0.227 [-0.087, +0.542] | +0.059 [-0.051, +0.169] | +0.059 [-0.051, +0.169] |
| Spearman with the later within-archetype delta | +0.020 [-0.114, +0.153] | -0.177 [-0.561, +0.207] | +0.038 [-0.080, +0.156] | -0.002 [-0.072, +0.067] | -0.002 [-0.072, +0.067] |
| later field delta of the top 50, points | +3.62 [+0.50, +6.74] | +1.63 [-0.08, +3.35] | +3.70 [+0.72, +6.69] | +2.35 [-0.62, +5.33] | +2.35 [-0.62, +5.33] |
| later within-archetype delta of the top 50, points | +2.76 [-5.97, +11.48] | +2.43 [-5.02, +9.89] | +4.20 [-4.28, +12.67] | +4.93 [-0.62, +10.49] | +4.93 [-0.62, +10.49] |
| Spearman with the same method fitted on the later window* | +0.241 | +0.285 | +0.293 | +0.204 | +0.204 |
| share of the top 50 also in the later window's* | +0.06 | +0.36 | +0.14 | +0.22 | +0.22 |

Paired differences (probability above 0 in parentheses):

| metric | v1-fitted − v1 | v1-capped − v1 | v1-capped − v1-fitted | v2 − v1 | v2 − v1-fitted | v2-nc − v2 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Spearman with the later field delta | -0.442 [-0.833, -0.052] (0.01) | -0.034 [-0.066, -0.002] (0.02) | +0.408 [+0.041, +0.776] (0.99) | -0.202 [-0.527, +0.123] (0.11) | +0.240 [+0.045, +0.436] (0.99) | +0.000 [+0.000, +0.000] (0.00) |
| Spearman with the later within-archetype delta | -0.197 [-0.563, +0.170] (0.15) | +0.018 [-0.015, +0.051] (0.86) | +0.215 [-0.146, +0.575] (0.88) | -0.022 [-0.143, +0.099] (0.36) | +0.174 [-0.232, +0.580] (0.80) | +0.000 [+0.000, +0.000] (0.00) |
| later field delta of the top 50, points | -1.98 [-5.32, +1.35] (0.12) | +0.09 [-0.94, +1.11] (0.56) | +2.07 [-0.62, +4.76] (0.93) | -1.27 [-2.55, +0.01] (0.03) | +0.72 [-2.05, +3.49] (0.69) | +0.00 [+0.00, +0.00] (0.00) |
| later within-archetype delta of the top 50, points | -0.32 [-4.65, +4.00] (0.44) | +1.44 [+0.06, +2.83] (0.98) | +1.77 [-1.76, +5.29] (0.84) | +2.18 [-1.79, +6.14] (0.86) | +2.50 [-0.82, +5.82] (0.93) | +0.00 [+0.00, +0.00] (0.00) |
| Spearman with the same method fitted on the later window* | +0.044 | +0.052 | +0.009 | -0.037 | -0.081 | +0.000 |
| share of the top 50 also in the later window's* | +0.30 | +0.08 | -0.22 | +0.16 | -0.14 | +0.00 |

Each component ranked on its own, Spearman with later results:

| component | later field delta | later within-archetype delta |
| --- | ---: | ---: |
| field delta, 60 games | +0.213 [-0.140, +0.565] | +0.030 [-0.142, +0.203] |
| field delta, fitted | n/a | n/a |
| share | -0.181 [-0.397, +0.035] | -0.177 [-0.561, +0.207] |
| top-cut lift, 20 decks | +0.339 [+0.052, +0.625] | +0.074 [-0.011, +0.159] |
| within delta, fitted | +0.161 [+0.036, +0.285] | +0.150 [-0.031, +0.331] |

Components as predictions of the later window: log-likelihood gain per 1,000 later games (or known top-cut results) over predicting the later field rate for every card, and the calibration slope of later on predicted deltas (1 = calibrated, below 1 = too little shrinkage):

| component | v1 prior | fitted prior | fitted − v1 | capped prior | capped − v1 |
| --- | ---: | ---: | ---: | ---: | ---: |
| win rate: log-likelihood gain | +0.248 [-1.581, +2.077] | +0.000 [+0.000, +0.000] | -0.248 [-2.077, +1.581] | +0.268 [-0.028, +0.563] | +0.020 [-1.534, +1.573] |
| win rate: calibration slope | +0.630 [-0.316, +1.576] | n/a | n/a | +3.113 [-0.015, +6.240] | +2.483 [+0.049, +4.917] |
| top-cut rate: log-likelihood gain | +5.818 [-13.997, +25.633] | +0.000 [+0.000, +0.000] | -5.818 [-25.633, +13.997] | +0.572 [-0.507, +1.651] | -5.246 [-23.982, +13.490] |
| top-cut rate: calibration slope | +0.971 [-0.667, +2.608] | n/a | n/a | +8.144 [-5.405, +21.693] | +7.173 [-4.750, +19.097] |

| within-archetype delta | unshrunk | fitted shrinkage | fitted, no commanders |
| --- | ---: | ---: | ---: |
| log-likelihood gain | -8.016 [-11.363, -4.669] | +0.550 [-0.293, +1.394] | +0.550 [-0.293, +1.394] |
| calibration slope | +0.096 [-0.059, +0.252] | +0.841 [+0.339, +1.343] | +0.841 [+0.339, +1.343] |

Win-rate prior strength against held-out log-likelihood gain:

| prior games | 5 | 10 | 20 | 40 | 60 | 100 | 200 | 400 | 1000 | 3000 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| gain per 1,000 later games | -5.011 | -2.578 | -0.965 | -0.048 | +0.248 | +0.440 | +0.488 | +0.414 | +0.268 | +0.126 |

Later results by score decile, pooled over cutoffs (field delta / within-archetype delta, points):

| score | v1 (published configuration) | v1 with fitted priors | v1 with fitted priors, capped, never dropped | v2 prototype | v2, commanders out of the within delta |
| --- | ---: | ---: | ---: | ---: | ---: |
| 90-100 | +3.39 / +2.88 | +1.69 / +2.49 | +3.53 / +3.73 | +2.41 / +4.97 | +2.41 / +4.97 |
| 80-90 | +2.49 / +5.87 | +1.92 / +3.78 | +1.12 / +1.62 | +1.34 / +1.47 | +1.34 / +1.47 |
| 70-80 | +2.21 / +5.63 | +2.21 / +2.14 | +2.55 / +6.96 | +2.95 / +4.93 | +2.95 / +4.93 |
| 60-70 | +2.07 / +3.01 | +4.28 / +7.72 | +2.11 / +3.15 | +2.38 / +6.76 | +2.38 / +6.76 |
| 50-60 | +2.34 / +5.57 | +1.70 / +5.29 | +3.37 / +7.93 | +1.70 / +5.29 | +1.70 / +5.29 |
| 40-50 | +3.16 / +6.94 | n/a / n/a | +4.88 / +9.86 | +1.22 / -0.41 | +1.22 / -0.41 |
| 30-40 | +2.24 / +9.82 | n/a / n/a | +3.48 / +8.43 | n/a / n/a | n/a / n/a |
| 20-30 | -1.61 / +2.82 | +2.86 / +5.46 | -2.61 / +1.43 | +2.86 / +5.46 | +2.86 / +5.46 |
| 10-20 | -0.39 / -0.82 | n/a / n/a | -0.59 / +3.95 | n/a / n/a | n/a / n/a |
| 0-10 | -0.23 / -0.79 | n/a / n/a | -0.51 / -2.14 | n/a / n/a | n/a / n/a |

_1 s._

## 7pt Highlander (2024-07-01 to 2026-10-01)

Run file `scores-ea74fb7a3260094e0644b114ca2686800baa3e32d2e986343d3dd67b80b633fc.json`; 22 events, 265 decks.
Cutoffs without enough data: 2025-07-01: 8 training and 32 test decks; 2025-10-01: 40 training and 106 test decks; 2026-01-01: 146 training and 48 test decks; 2026-04-01: 194 training and 18 test decks; 2026-07-01: 212 training and 53 test decks.

No cutoff has enough decks on both sides; not backtested.

## Pauper EDH (2024-01-01 to 2026-10-01)

Run file `scores-538683affcce423b5df5013618a861be72f8f2c783d4db34b466dd2d0ee263ee.json`; 14 events, 233 decks.
Cutoffs without enough data: 2025-10-01: 15 training and 56 test decks; 2026-01-01: 71 training and 52 test decks; 2026-04-01: 123 training and 8 test decks; 2026-07-01: 131 training and 102 test decks.

No cutoff has enough decks on both sides; not backtested.

## Canadian Highlander (2025-01-01 to 2026-10-01)

Run file `scores-7a1e1a56a694c1bda3e9367431048e86472aff853f58971d3669b91d2a22b03a.json`; 16 events, 208 decks.
Cutoffs without enough data: 2025-10-01: 44 training and 0 test decks; 2026-01-01: 44 training and 23 test decks; 2026-04-01: 67 training and 67 test decks; 2026-07-01: 134 training and 74 test decks.

No cutoff has enough decks on both sides; not backtested.

## Standard (2024-01-01 to 2026-10-01)

Run file `scores-73d68a715ae6d522d043b043dde6bf109cd7a231edf25f35fb65cf4afaec2b67.json`; 10 events, 114 decks.
Cutoffs without enough data: 2025-10-01: 24 training and 24 test decks; 2026-01-01: 48 training and 33 test decks; 2026-04-01: 81 training and 23 test decks; 2026-07-01: 104 training and 10 test decks.

No cutoff has enough decks on both sides; not backtested.

## Duel Commander (2024-07-01 to 2026-10-01)

Run file `scores-b58185c9f8e58e66b0ad8a39364f81612c4ffa62ec62641d5868bb2871650d9a.json`; 8 events, 106 decks.
Cutoffs without enough data: 2025-07-01: 22 training and 11 test decks; 2025-10-01: 33 training and 4 test decks; 2026-01-01: 37 training and 7 test decks; 2026-04-01: 44 training and 43 test decks; 2026-07-01: 87 training and 19 test decks.

No cutoff has enough decks on both sides; not backtested.

## Casual EDH (2026-07-01 to 2026-10-01)

Run file `scores-c43bd9a2314070827451cc70f3ba272e3829ab05e5a7d574923ab43353e94ece.json`; 6 events, 98 decks.

No cutoff has enough decks on both sides; not backtested.

## Old School 93/94 (2025-01-01 to 2026-10-01)

Run file `scores-134a8de5328044af90944c2331866d943dba1cb11b65c920464ac68b585a6963.json`; 3 events, 32 decks.
Cutoffs without enough data: 2025-10-01: 8 training and 20 test decks; 2026-01-01: 28 training and 0 test decks; 2026-04-01: 28 training and 0 test decks; 2026-07-01: 28 training and 4 test decks.

No cutoff has enough decks on both sides; not backtested.

## Tiny Leaders (2025-01-01 to 2026-10-01)

Run file `scores-61ffca173afcfa26ef336889433a769ecc059f229298554a2df8108f875d2c37.json`; 3 events, 28 decks.
Cutoffs without enough data: 2025-07-01: 8 training and 0 test decks; 2025-10-01: 8 training and 0 test decks; 2026-01-01: 8 training and 0 test decks; 2026-04-01: 8 training and 0 test decks; 2026-07-01: 8 training and 20 test decks.

No cutoff has enough decks on both sides; not backtested.

## Sealed (2025-07-01 to 2026-10-01)

Run file `scores-becc5c59258ead551e2a72133c0739704fe6e7aa397dc8c35966ffc246a69a1f.json`; 1 events, 5 decks.
Cutoffs without enough data: 2026-07-01: 5 training and 0 test decks.

No cutoff has enough decks on both sides; not backtested.


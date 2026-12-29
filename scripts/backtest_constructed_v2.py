"""Temporal out-of-sample backtest of the Constructed score v1 against the v2 prototype.

``prototype_constructed_v2.py`` compared rankings in sample: every method saw the whole
window it was judged on. This script asks the question a ranking has to answer for a
reader, which is whether it says anything about results that had not happened yet.

For each cohort (a published run file with a deck list) and each quarterly cutoff:

1. every method is fitted on the events dated before the cutoff only: the field rates,
   the scored population, the fitted priors, the archetype totals and the commander flags
   all come from those decks;
2. the decks of the next ``--horizon-months`` are the outcome: for each card, the later
   win rate of its decks against the later field, and against the later decks of the
   same archetype that did not play it (the leave-one-out contrast of the prototype);
3. each method's ranking is scored against those outcomes (rank correlation, the pooled
   later results of its top cards, a calibration table by score decile), its components
   are scored as predictions (held-out log-likelihood and calibration slope of the
   shrunk win rate, top-cut rate and within-archetype delta), and its stability is the
   agreement of the ranking with the same method fitted on the later window alone.

Uncertainty comes from a cluster bootstrap over the test events, with each cutoff's
training fit held fixed: a resampled training event would count twice, and the prior
fits would read the copy as independent evidence. A resampled test window is noisier than
the real one, which pulls every correlation with it toward 0, so the bootstrap is used
for the standard error only: an interval is the point estimate +- 1.96 standard errors.
Differences between methods are paired within a replicate.

Methods compared:

- ``v1``: ``constructed-score-v1`` in its published configuration (60 games, 20 decks,
  60/25/15), recomputed on the training window;
- ``v1-fitted``: the same blend with both priors fitted per cohort by the prototype's
  beta-binomial fit, and a component dropped when the fit finds no between-card variance;
- ``v1-capped``: the fitted priors without that gate: a fit at its bound is capped at
  ``PRIOR_CAP`` and the component kept (a strong but finite shrinkage, not a removal);
- ``v2``: the prototype's v2 (fitted priors and the within-archetype delta, 35/25/25/15);
- ``v2-nc``: v2 with commander cards left out of the within-archetype component, the
  change the prototype's note recommends.

Usage::

    python scripts/backtest_constructed_v2.py analytics/data/local/score-runs --out report.md
    python scripts/backtest_constructed_v2.py <run.json> --replicates 50 --json numbers.json
    python scripts/backtest_constructed_v2.py analytics/data/local/score-runs --check-v1

``--check-v1`` recomputes v1 over each run's whole window and compares it with the
published scores, which validates the vectorised reimplementation before it is trusted
on sub-windows.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
import time
import warnings
from collections.abc import Callable, Iterable, Sequence
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

import numpy as np
import prototype_constructed_v2 as proto
from numpy.typing import NDArray

Vector = NDArray[np.float64]
Index = NDArray[np.intp]
Mask = NDArray[np.bool_]

# --- configuration -----------------------------------------------------------------------

METHODS = ("v1", "v1-fitted", "v1-capped", "v2", "v2-nc")
METHOD_LABELS = {
    "v1": "v1 (published configuration)",
    "v1-fitted": "v1 with fitted priors",
    "v1-capped": "v1 with fitted priors, capped, never dropped",
    "v2": "v2 prototype",
    "v2-nc": "v2, commanders out of the within delta",
}
# The paired differences the report prints, as (minuend, subtrahend).
CONTRASTS = (
    ("v1-fitted", "v1"),
    ("v1-capped", "v1"),
    ("v1-capped", "v1-fitted"),
    ("v2", "v1"),
    ("v2", "v1-fitted"),
    ("v2-nc", "v2"),
)
# v1-capped's ceiling on a fitted prior strength, in games or decks: the largest value at
# which the held-out log-likelihood still peaked in any cohort of the first backtest.
PRIOR_CAP = 1000.0
# Win-rate prior strengths whose held-out log-likelihood is tabulated, to show where the
# out-of-sample optimum lies against the hand-set 60 and the fitted value.
PRIOR_GRID = (5.0, 10.0, 20.0, 40.0, 60.0, 100.0, 200.0, 400.0, 1000.0, 3000.0)
DECILES = 10


@dataclass(frozen=True)
class Config:
    horizon_months: int = 3
    gap_days: int = 0  # embargo between the last training day and the first test day
    min_train_decks: int = 200
    min_test_decks: int = 100
    min_test_games: float = 30.0  # a card's later games before it enters the field correlation
    min_test_within: float = 20.0  # a card's later effective games before the within one
    top_k: int = 50
    replicates: int = 200
    seed: int = 20261117


# --- vectorised numerics -----------------------------------------------------------------

_LANCZOS_G = 7.0
_LANCZOS = (
    0.99999999999980993,
    676.5203681218851,
    -1259.1392167224028,
    771.32342877765313,
    -176.61502916214059,
    12.507343278686905,
    -0.13857109526572012,
    9.9843695780195716e-6,
    1.5056327351493116e-7,
)
_HALF_LOG_TAU = 0.5 * math.log(2 * math.pi)


def lgamma(x: Vector) -> Vector:
    """log Gamma(x) for x > 0, elementwise (Lanczos, g = 7), to about 1e-13 relative."""

    x = np.asarray(x, dtype=np.float64)
    small = x < 0.5
    # Reflection for small x: Gamma(x) Gamma(1 - x) = pi / sin(pi x).
    z = np.where(small, 1.0 - x, x) - 1.0
    series = np.full_like(z, _LANCZOS[0])
    for i, coefficient in enumerate(_LANCZOS[1:], start=1):
        series += coefficient / (z + i)
    t = z + _LANCZOS_G + 0.5
    large = _HALF_LOG_TAU + (z + 0.5) * np.log(t) - t + np.log(series)
    with np.errstate(divide="ignore", invalid="ignore"):
        reflected = np.log(np.pi / np.abs(np.sin(np.pi * x))) - large
    return np.where(small, reflected, large)


def lbeta(x: Vector, y: Vector) -> Vector:
    return lgamma(x) + lgamma(y) - lgamma(np.asarray(x) + np.asarray(y))


@dataclass(frozen=True)
class Prior:
    strength: float
    flat: bool  # the fit found no between-card variance: the component is dropped


def fit_strength(successes: Vector, trials: Vector, mean: float | None) -> Prior:
    """The prototype's beta-binomial prior strength at a fixed mean, vectorised."""

    keep = trials > 0
    s, n = successes[keep], trials[keep]
    if s.size == 0 or mean is None or not 0 < mean < 1:
        return Prior(proto.PRIOR_UPPER_BOUND, True)

    def log_likelihood(log_k: float) -> float:
        k = math.exp(log_k)
        a, b = k * mean, k * (1 - mean)
        base = math.lgamma(a) + math.lgamma(b) - math.lgamma(a + b)
        return float(np.sum(lbeta(a + s, b + n - s))) - s.size * base

    best = math.exp(
        proto.golden_section_max(
            log_likelihood, math.log(proto.PRIOR_LOWER_BOUND), math.log(proto.PRIOR_UPPER_BOUND)
        )
    )
    return Prior(best, best >= proto.PRIOR_UPPER_BOUND * 0.99)


def fit_tau2(deltas: Vector, variances: Vector) -> float:
    """The prototype's random-effects variance, vectorised; 0 when there is none."""

    keep = variances > 0
    d, v = deltas[keep], variances[keep]
    if d.size == 0:
        return 0.0

    def log_likelihood(log_tau2: float) -> float:
        total = math.exp(log_tau2) + v
        return float(-0.5 * np.sum(np.log(total) + d * d / total))

    tau2 = math.exp(proto.golden_section_max(log_likelihood, math.log(1e-10), math.log(1.0)))
    return 0.0 if tau2 <= 2e-10 else tau2


def percentile_ranks(values: Vector, mask: Mask) -> Vector:
    """Mid-rank percentiles in (0, 1) among ``values[mask]``; NaN elsewhere.

    Ties share their average rank, exactly as ``prototype_constructed_v2.percentiles``.
    """

    result = np.full(values.shape, np.nan)
    chosen = values[mask]
    if chosen.size == 0:
        return result
    _, inverse, counts = np.unique(chosen, return_inverse=True, return_counts=True)
    ends = np.cumsum(counts)
    mid_ranks = (ends - counts + ends) / 2.0
    result[mask] = mid_ranks[inverse] / chosen.size
    return result


def spearman(a: Vector, b: Vector, mask: Mask) -> float:
    keep = mask & np.isfinite(a) & np.isfinite(b)
    if int(keep.sum()) < 3:
        return math.nan
    ra = percentile_ranks(a, keep)[keep]
    rb = percentile_ranks(b, keep)[keep]
    ra, rb = ra - ra.mean(), rb - rb.mean()
    denominator = math.sqrt(float(np.sum(ra * ra) * np.sum(rb * rb)))
    return float(np.sum(ra * rb)) / denominator if denominator else math.nan


# --- the run file ------------------------------------------------------------------------


@dataclass(frozen=True)
class RunData:
    """A run's decks and scored cards as arrays, with every event dated."""

    path: Path
    format_name: str
    starts_on: date
    ends_before: date
    players_per_game: int
    event_dates: tuple[date, ...]
    deck_event: Index
    deck_points: Vector  # 0 when the deck has no complete record
    deck_games: Vector
    deck_cut_made: Vector  # 1 made, 0 did not or unknown
    deck_cut_known: Vector  # 1 when the top-cut result is known
    deck_archetype: Index  # -1 when the deck has no archetype
    archetypes: int
    card_ids: tuple[str, ...]
    card_names: tuple[str, ...]
    card_order: Index  # rank of each card id, the tie-break of every top-k
    pair_deck: Index  # one entry per (deck, scored card) the deck plays
    pair_card: Index
    group_pair: Index  # the labelled pairs: index into pair_*
    group_of: Index  # each labelled pair's (card, archetype) group
    group_card: Index
    group_archetype: Index
    commander_deck: Index  # one entry per (deck, commander card)
    commander_card: Index
    published_v1: dict[str, float]

    @property
    def events(self) -> int:
        return len(self.event_dates)

    @property
    def cards(self) -> int:
        return len(self.card_ids)

    @property
    def window(self) -> str:
        return f"{self.starts_on.isoformat()} to {self.ends_before.isoformat()}"


def load_run(path: Path) -> RunData:
    with path.open(encoding="utf-8") as handle:
        doc = json.load(handle)
    if "decks" not in doc:
        raise ValueError(f"{path.name}: run has no deck list (needs card-usage-v7 or later)")
    cohort = doc["cohort"]
    rules = cohort["rules"]
    players_per_game = int(
        cohort["performance"].get("players_per_game", rules.get("players_per_game", 2))
    )
    event_index: dict[str, int] = {}
    event_dates: list[date] = []
    for event in cohort["events"]:
        event_index[event["source_event_id"]] = len(event_dates)
        event_dates.append(date.fromisoformat(event["occurred_on"]))

    decks = doc["decks"]
    n_decks = len(decks)
    deck_event = np.empty(n_decks, dtype=np.intp)
    points = np.zeros(n_decks)
    games = np.zeros(n_decks)
    cut_made = np.zeros(n_decks)
    cut_known = np.zeros(n_decks)
    archetype_ids: dict[str, int] = {}
    deck_archetype = np.full(n_decks, -1, dtype=np.intp)
    for position, deck in enumerate(decks):
        deck_event[position] = event_index[deck["source_event_id"]]
        record = proto.deck_record(deck.get("record"), players_per_game)
        if record is not None:
            points[position], games[position] = record.points, record.games
        if deck.get("made_top_cut") is not None:
            cut_known[position] = 1.0
            cut_made[position] = 1.0 if deck["made_top_cut"] else 0.0
        label = deck.get("archetype")
        if label is not None:
            deck_archetype[position] = archetype_ids.setdefault(label, len(archetype_ids))

    scored = [card for card in doc["cards"] if card.get("scored")]
    card_ids = tuple(card["oracle_id"] for card in scored)
    card_index = {card_id: i for i, card_id in enumerate(card_ids)}
    lengths = [len(card.get("decks") or []) for card in scored]
    pair_card = np.repeat(np.arange(len(scored), dtype=np.intp), lengths)
    pair_deck = (
        np.concatenate([np.asarray(card.get("decks") or [], dtype=np.intp) for card in scored])
        if scored
        else np.empty(0, dtype=np.intp)
    )

    # Each labelled (deck, card) pair belongs to one (card, archetype) group.
    n_archetypes = max(len(archetype_ids), 1)
    group_pair = np.flatnonzero(deck_archetype[pair_deck] >= 0).astype(np.intp)
    keys = pair_card[group_pair] * n_archetypes + deck_archetype[pair_deck[group_pair]]
    unique_keys, group_of = np.unique(keys, return_inverse=True)

    commander_deck: list[int] = []
    commander_card: list[int] = []
    for position, deck in enumerate(decks):
        for commander in deck.get("commanders") or ():
            if commander in card_index:
                commander_deck.append(position)
                commander_card.append(card_index[commander])

    published = next(
        (run for run in doc.get("runs", []) if run["method_id"] == "constructed-score"), None
    )
    published_v1 = (
        {
            row["card_id"]: row["values"]["score"]
            for row in published["scores"]
            if row["values"].get("score") is not None
        }
        if published
        else {}
    )
    return RunData(
        path=path,
        format_name=rules["format_name"],
        starts_on=date.fromisoformat(rules["starts_on"]),
        ends_before=date.fromisoformat(rules["ends_before"]),
        players_per_game=players_per_game,
        event_dates=tuple(event_dates),
        deck_event=deck_event,
        deck_points=points,
        deck_games=games,
        deck_cut_made=cut_made,
        deck_cut_known=cut_known,
        deck_archetype=deck_archetype,
        archetypes=len(archetype_ids),
        card_ids=card_ids,
        card_names=tuple(card["name"] for card in scored),
        card_order=np.argsort(np.argsort(np.array(card_ids, dtype=object))).astype(np.intp),
        pair_deck=pair_deck,
        pair_card=pair_card,
        group_pair=group_pair,
        group_of=group_of.astype(np.intp),
        group_card=(unique_keys // n_archetypes).astype(np.intp),
        group_archetype=(unique_keys % n_archetypes).astype(np.intp),
        commander_deck=np.asarray(commander_deck, dtype=np.intp),
        commander_card=np.asarray(commander_card, dtype=np.intp),
        published_v1=published_v1,
    )


# --- a window: the cohort as seen through event weights ----------------------------------


@dataclass(frozen=True)
class Window:
    """Every per-card statistic the methods use, from the decks of weighted events.

    An event's weight is how many times it is counted: 1 or 0 for a plain split, the
    multinomial count in a bootstrap replicate. Nothing outside the weighted events
    reaches any field of a window.
    """

    decks: float
    field_points: float
    field_games: float
    field_cut_made: float
    field_cut_known: float
    deck_count: Vector
    points: Vector
    games: Vector
    cut_made: Vector
    cut_known: Vector
    commander_decks: Vector
    within_weight: Vector  # sum over archetypes with a contrast of w_a
    within_contrast: Vector  # sum of w_a d_a

    @property
    def population(self) -> Mask:
        return self.deck_count > 0

    @property
    def field_win_rate(self) -> float | None:
        return self.field_points / self.field_games if self.field_games > 0 else None

    @property
    def field_cut_rate(self) -> float | None:
        return self.field_cut_made / self.field_cut_known if self.field_cut_known > 0 else None


def aggregate(run: RunData, event_weights: Vector) -> Window:
    deck_w = event_weights[run.deck_event]
    pair_w = deck_w[run.pair_deck]
    n_cards = run.cards

    def per_card(values: Vector) -> Vector:
        return np.bincount(run.pair_card, weights=pair_w * values[run.pair_deck], minlength=n_cards)

    # Within-archetype contrast, leave-one-out: in each archetype with decks both with and
    # without the card, w_a = n_with n_without / (n_with + n_without), d_a = the rate gap.
    archetype = run.deck_archetype
    labelled = archetype >= 0
    n_arch = max(run.archetypes, 1)
    arch_points = np.bincount(
        archetype[labelled], weights=(deck_w * run.deck_points)[labelled], minlength=n_arch
    )
    arch_games = np.bincount(
        archetype[labelled], weights=(deck_w * run.deck_games)[labelled], minlength=n_arch
    )
    labelled_decks = run.pair_deck[run.group_pair]
    labelled_w = pair_w[run.group_pair]
    n_groups = run.group_card.size
    own_points = np.bincount(
        run.group_of, weights=labelled_w * run.deck_points[labelled_decks], minlength=n_groups
    )
    own_games = np.bincount(
        run.group_of, weights=labelled_w * run.deck_games[labelled_decks], minlength=n_groups
    )
    other_points = arch_points[run.group_archetype] - own_points
    other_games = arch_games[run.group_archetype] - own_games
    # Games are integer counts times integer weights, so these differences are exact.
    contrast_exists = (own_games > 0) & (other_games > 0)
    og, xg = own_games[contrast_exists], other_games[contrast_exists]
    w = og * xg / (og + xg)
    d = own_points[contrast_exists] / og - other_points[contrast_exists] / xg
    group_card = run.group_card[contrast_exists]

    return Window(
        decks=float(deck_w.sum()),
        field_points=float(np.dot(deck_w, run.deck_points)),
        field_games=float(np.dot(deck_w, run.deck_games)),
        field_cut_made=float(np.dot(deck_w, run.deck_cut_made)),
        field_cut_known=float(np.dot(deck_w, run.deck_cut_known)),
        deck_count=np.bincount(run.pair_card, weights=pair_w, minlength=n_cards),
        points=per_card(run.deck_points),
        games=per_card(run.deck_games),
        cut_made=per_card(run.deck_cut_made),
        cut_known=per_card(run.deck_cut_known),
        commander_decks=np.bincount(
            run.commander_card, weights=deck_w[run.commander_deck], minlength=n_cards
        ),
        within_weight=np.bincount(group_card, weights=w, minlength=n_cards),
        within_contrast=np.bincount(group_card, weights=w * d, minlength=n_cards),
    )


# --- the methods -------------------------------------------------------------------------


@dataclass(frozen=True)
class Fits:
    win_rate: Prior
    top_cut: Prior
    within: float  # equivalent prior in games; inf when no between-card variance
    within_no_commanders: float


def within_eligible(window: Window, exclude_commanders: bool) -> Mask:
    eligible = window.population & (window.within_weight >= proto.MIN_WITHIN_EFFECTIVE_GAMES)
    if exclude_commanders:
        eligible &= window.commander_decks == 0
    return eligible


def fit_within(window: Window, exclude_commanders: bool) -> float:
    f = window.field_win_rate
    if f is None or not 0 < f < 1:
        return math.inf
    eligible = within_eligible(window, exclude_commanders)
    weight = window.within_weight[eligible]
    noise = f * (1 - f)
    tau2 = fit_tau2(window.within_contrast[eligible] / weight, noise / weight)
    return noise / tau2 if tau2 > 0 else math.inf


def fit_window(window: Window) -> Fits:
    population = window.population
    win = fit_strength(window.points[population], window.games[population], window.field_win_rate)
    cut_rate = window.field_cut_rate
    cut = (
        fit_strength(window.cut_made[population], window.cut_known[population], cut_rate)
        if cut_rate
        else Prior(proto.PRIOR_UPPER_BOUND, True)
    )
    return Fits(win, cut, fit_within(window, False), fit_within(window, True))


def unknown(window: Window) -> Vector:
    return np.full(window.deck_count.shape, np.nan)


def field_delta(window: Window, strength: float) -> Vector:
    f = window.field_win_rate
    if f is None:
        return unknown(window)
    known = window.population & (window.games > 0)
    shrunk = (window.points + strength * f) / (window.games + strength)
    return np.where(known, shrunk - f, np.nan)


def cut_lift(window: Window, strength: float) -> Vector:
    rate = window.field_cut_rate
    if not rate:
        return unknown(window)
    known = window.population & (window.cut_known > 0)
    shrunk = (window.cut_made + strength * rate) / (window.cut_known + strength)
    return np.where(known, shrunk / rate, np.nan)


def within_delta(window: Window, strength: float, exclude_commanders: bool) -> Vector:
    if not math.isfinite(strength):
        return unknown(window)
    eligible = within_eligible(window, exclude_commanders)
    with np.errstate(divide="ignore", invalid="ignore"):  # 0 / 0 off the eligible cards
        shrunk = window.within_contrast / (window.within_weight + strength)
    return np.where(eligible, shrunk, np.nan)


def share(window: Window) -> Vector:
    return np.where(window.population, window.deck_count / max(window.decks, 1.0), np.nan)


def blend(components: Sequence[tuple[float, Vector]], population: Mask) -> Vector:
    """Percentile of the weighted mean of component percentiles, as the prototype."""

    numerator = np.zeros(population.shape)
    weight = np.zeros(population.shape)
    for component_weight, values in components:
        known = population & np.isfinite(values)
        if not known.any():
            continue
        numerator[known] += component_weight * percentile_ranks(values, known)[known]
        weight[known] += component_weight
    scored = population & (weight > 0)
    blended = np.where(scored, numerator / np.where(weight > 0, weight, 1.0), np.nan)
    return 100.0 * percentile_ranks(blended, scored)


def score_v1(window: Window, _: Fits) -> Vector:
    w_win, w_cut, w_share = proto.V1_WEIGHTS
    return blend(
        (
            (w_win, field_delta(window, proto.V1_WIN_RATE_PRIOR_GAMES)),
            (w_cut, cut_lift(window, proto.V1_TOP_CUT_PRIOR_DECKS)),
            (w_share, share(window)),
        ),
        window.population,
    )


def gated_field_delta(window: Window, fits: Fits) -> Vector:
    if fits.win_rate.flat:
        return unknown(window)
    return field_delta(window, fits.win_rate.strength)


def gated_cut_lift(window: Window, fits: Fits) -> Vector:
    if fits.top_cut.flat:
        return unknown(window)
    return cut_lift(window, fits.top_cut.strength)


def score_v1_fitted(window: Window, fits: Fits) -> Vector:
    w_win, w_cut, w_share = proto.V1_WEIGHTS
    return blend(
        (
            (w_win, gated_field_delta(window, fits)),
            (w_cut, gated_cut_lift(window, fits)),
            (w_share, share(window)),
        ),
        window.population,
    )


def score_v1_capped(window: Window, fits: Fits) -> Vector:
    w_win, w_cut, w_share = proto.V1_WEIGHTS
    return blend(
        (
            (w_win, field_delta(window, min(fits.win_rate.strength, PRIOR_CAP))),
            (w_cut, cut_lift(window, min(fits.top_cut.strength, PRIOR_CAP))),
            (w_share, share(window)),
        ),
        window.population,
    )


def _score_v2(window: Window, fits: Fits, exclude_commanders: bool) -> Vector:
    w_win, w_within, w_cut, w_share = proto.V2_WEIGHTS
    strength = fits.within_no_commanders if exclude_commanders else fits.within
    return blend(
        (
            (w_win, gated_field_delta(window, fits)),
            (w_within, within_delta(window, strength, exclude_commanders)),
            (w_cut, gated_cut_lift(window, fits)),
            (w_share, share(window)),
        ),
        window.population,
    )


def score_v2(window: Window, fits: Fits) -> Vector:
    return _score_v2(window, fits, exclude_commanders=False)


def score_v2_nc(window: Window, fits: Fits) -> Vector:
    return _score_v2(window, fits, exclude_commanders=True)


SCORERS: dict[str, Callable[[Window, Fits], Vector]] = {
    "v1": score_v1,
    "v1-fitted": score_v1_fitted,
    "v1-capped": score_v1_capped,
    "v2": score_v2,
    "v2-nc": score_v2_nc,
}


# --- splits ------------------------------------------------------------------------------


def add_months(day: date, months: int) -> date:
    index = day.year * 12 + day.month - 1 + months
    return date(index // 12, index % 12 + 1, 1)


@dataclass(frozen=True)
class Split:
    cutoff: date
    test_starts: date  # cutoff + gap
    test_ends: date  # exclusive
    train_events: Index
    test_events: Index
    train_decks: int
    test_decks: int


def plan_splits(run: RunData, config: Config) -> tuple[list[Split], list[str]]:
    """Quarterly cutoffs with enough decks on both sides; the rest with their reasons."""

    dates = np.array([d.toordinal() for d in run.event_dates], dtype=np.int64)
    decks_per_event = np.bincount(run.deck_event, minlength=run.events)
    first = min(run.event_dates, default=run.starts_on)
    cutoff = add_months(date(first.year, 3 * ((first.month - 1) // 3) + 1, 1), 3)
    splits: list[Split] = []
    rejected: list[str] = []
    while cutoff < run.ends_before:
        test_starts = date.fromordinal(cutoff.toordinal() + config.gap_days)
        test_ends = min(add_months(cutoff, config.horizon_months), run.ends_before)
        train = np.flatnonzero(dates < cutoff.toordinal()).astype(np.intp)
        test = np.flatnonzero(
            (dates >= test_starts.toordinal()) & (dates < test_ends.toordinal())
        ).astype(np.intp)
        train_decks = int(decks_per_event[train].sum())
        test_decks = int(decks_per_event[test].sum())
        if train_decks < config.min_train_decks or test_decks < config.min_test_decks:
            rejected.append(
                f"{cutoff.isoformat()}: {train_decks} training and {test_decks} test decks"
            )
        else:
            splits.append(
                Split(cutoff, test_starts, test_ends, train, test, train_decks, test_decks)
            )
        cutoff = add_months(cutoff, 3)
    return splits, rejected


def split_weights(run: RunData, events: Index, rng: np.random.Generator | None) -> Vector:
    """1 per event of the split, or a multinomial resample of them (a cluster bootstrap)."""

    weights = np.zeros(run.events)
    if events.size == 0:
        return weights
    if rng is None:
        weights[events] = 1.0
    else:
        weights[events] = rng.multinomial(events.size, np.full(events.size, 1.0 / events.size))
    return weights


# --- evaluation --------------------------------------------------------------------------


def top_k(scores: Vector, order: Index, k: int) -> Index:
    """The k best-scored cards, ties broken by card id (as the prototype's ``top``)."""

    known = np.flatnonzero(np.isfinite(scores))
    ranked = known[np.lexsort((order[known], -scores[known]))]
    return ranked[:k]


def binomial_gain(successes: Vector, trials: Vector, predicted: Vector, base: float) -> float:
    """Held-out log-likelihood gain per 1,000 trials of ``predicted`` over ``base``."""

    keep = (trials > 0) & np.isfinite(predicted)
    if not keep.any() or not 0 < base < 1:
        return math.nan
    s, n = successes[keep], trials[keep]
    p = np.clip(predicted[keep], 1e-6, 1 - 1e-6)
    gain = s * np.log(p / base) + (n - s) * np.log((1 - p) / (1 - base))
    return 1000.0 * float(gain.sum()) / float(n.sum())


def calibration_slope(predicted_delta: Vector, observed_delta: Vector, weight: Vector) -> float:
    """Weighted least-squares slope through the origin of observed on predicted.

    1 means the predictions are calibrated, below 1 that they are too spread (too little
    shrinkage), above 1 that they are too timid (too much).
    """

    keep = (weight > 0) & np.isfinite(predicted_delta) & np.isfinite(observed_delta)
    denominator = float(np.sum(weight[keep] * predicted_delta[keep] ** 2))
    if denominator <= 0:
        return math.nan
    return float(np.sum(weight[keep] * predicted_delta[keep] * observed_delta[keep])) / denominator


def gaussian_gain(predicted: Vector, observed: Vector, weight: Vector, noise: float) -> float:
    """Log-likelihood gain per 1,000 effective games of ``predicted`` over 0.

    ``observed`` has variance ``noise / weight``; the gain is
    sum w (y^2 - (y - yhat)^2) / (2 noise).
    """

    keep = (weight > 0) & np.isfinite(predicted) & np.isfinite(observed)
    if not keep.any() or noise <= 0:
        return math.nan
    w, y, yhat = weight[keep], observed[keep], predicted[keep]
    gain = float(np.sum(w * (y * y - (y - yhat) ** 2))) / (2 * noise)
    return 1000.0 * gain / float(w.sum())


@dataclass(frozen=True)
class Trained:
    """Everything fitted on a training window; held fixed through the bootstrap."""

    window: Window
    fits: Fits
    scores: dict[str, Vector]  # per method
    components: dict[str, Vector]  # each component ranked on its own, a diagnostic
    win: dict[str, Vector]  # predicted win-rate delta to the field, per prior
    grid: dict[float, Vector]  # the same over PRIOR_GRID
    cut: dict[str, Vector]  # predicted top-cut lift, per prior
    within: dict[str, Vector]  # predicted within-archetype delta, per shrinkage


def methods_for(run: RunData) -> tuple[str, ...]:
    """v2-nc differs from v2 only where decks have commanders."""

    return METHODS if run.commander_card.size else tuple(m for m in METHODS if m != "v2-nc")


def train_methods(window: Window, methods: Sequence[str]) -> Trained:
    fits = fit_window(window)
    population = window.population
    # A dropped component predicts the field for every card: a gain of exactly 0.
    win = {
        "60": field_delta(window, proto.V1_WIN_RATE_PRIOR_GAMES),
        "fitted": np.where(population & (window.games > 0), 0.0, np.nan)
        if fits.win_rate.flat
        else field_delta(window, fits.win_rate.strength),
        "capped": field_delta(window, min(fits.win_rate.strength, PRIOR_CAP)),
    }
    cut = {
        "20": cut_lift(window, proto.V1_TOP_CUT_PRIOR_DECKS),
        "fitted": np.where(population & (window.cut_known > 0), 1.0, np.nan)
        if fits.top_cut.flat
        else cut_lift(window, fits.top_cut.strength),
        "capped": cut_lift(window, min(fits.top_cut.strength, PRIOR_CAP)),
    }
    within: dict[str, Vector] = {}
    for label, strength, exclude in (
        ("raw", 0.0, False),
        ("fitted", fits.within, False),
        ("fitted-nc", fits.within_no_commanders, True),
    ):
        within[label] = (
            within_delta(window, strength, exclude)
            if math.isfinite(strength)
            else np.where(within_eligible(window, exclude), 0.0, np.nan)
        )
    components = {
        "share": share(window),
        "field delta, 60 games": win["60"],
        "field delta, fitted": gated_field_delta(window, fits),
        "top-cut lift, 20 decks": cut["20"],
        "within delta, fitted": within_delta(window, fits.within, False),
    }
    return Trained(
        window=window,
        fits=fits,
        scores={name: SCORERS[name](window, fits) for name in methods},
        components=components,
        win=win,
        grid={strength: field_delta(window, strength) for strength in PRIOR_GRID},
        cut=cut,
        within=within,
    )


@dataclass(frozen=True)
class Targets:
    """The cards each correlation is taken over, fixed by the unresampled test window.

    A resampled event counts its decks twice, which would let a card with 20 later games
    pass a 30-game floor; fixing the set keeps every replicate about the same cards.
    """

    field_cards: Mask
    within_cards: Mask


def targets_for(trained: Trained, test: Window, config: Config) -> Targets:
    population = trained.window.population
    return Targets(
        population & (test.games >= config.min_test_games),
        population & (test.within_weight >= config.min_test_within),
    )


def later_deltas(test: Window) -> tuple[Vector, Vector]:
    """Each card's later field delta and later within-archetype delta (NaN when unseen)."""

    f = test.field_win_rate or 0.0
    with np.errstate(divide="ignore", invalid="ignore"):
        field_later = np.where(test.games > 0, test.points / test.games - f, np.nan)
        within_later = np.where(
            test.within_weight > 0, test.within_contrast / test.within_weight, np.nan
        )
    return field_later, within_later


def evaluate(
    run: RunData, trained: Trained, test: Window, targets: Targets, config: Config
) -> dict[str, float]:
    """Every metric that compares the fixed training fit with one (resampled) test window."""

    metrics: dict[str, float] = {}
    f_test = test.field_win_rate
    later_field, later_within = later_deltas(test)
    excess = test.points - (f_test or 0.0) * test.games

    for name, s in trained.scores.items():
        metrics[f"spearman_field:{name}"] = spearman(s, later_field, targets.field_cards)
        metrics[f"spearman_within:{name}"] = spearman(s, later_within, targets.within_cards)
        best = top_k(s, run.card_order, config.top_k)
        games = float(test.games[best].sum())
        metrics[f"top_field:{name}"] = (
            100.0 * float(excess[best].sum()) / games if games > 0 else math.nan
        )
        weight = float(test.within_weight[best].sum())
        metrics[f"top_within:{name}"] = (
            100.0 * float(test.within_contrast[best].sum()) / weight if weight > 0 else math.nan
        )
    for label, values in trained.components.items():
        metrics[f"component_field:{label}"] = spearman(values, later_field, targets.field_cards)
        metrics[f"component_within:{label}"] = spearman(values, later_within, targets.within_cards)

    if f_test is not None and trained.window.field_win_rate is not None:
        for label, predicted in trained.win.items():
            metrics[f"win_gain:{label}"] = binomial_gain(
                test.points, test.games, f_test + predicted, f_test
            )
            metrics[f"win_slope:{label}"] = calibration_slope(predicted, later_field, test.games)
        for strength, predicted in trained.grid.items():
            metrics[f"win_grid:{strength:g}"] = binomial_gain(
                test.points, test.games, f_test + predicted, f_test
            )

    cut_test = test.field_cut_rate
    if trained.window.field_cut_rate and cut_test:
        with np.errstate(divide="ignore", invalid="ignore"):
            observed_cut = np.where(
                test.cut_known > 0, test.cut_made / test.cut_known - cut_test, np.nan
            )
        for label, lift in trained.cut.items():
            predicted_rate = cut_test * lift
            metrics[f"cut_gain:{label}"] = binomial_gain(
                test.cut_made, test.cut_known, predicted_rate, cut_test
            )
            metrics[f"cut_slope:{label}"] = calibration_slope(
                predicted_rate - cut_test, observed_cut, test.cut_known
            )

    if f_test is not None and 0 < f_test < 1:
        noise = f_test * (1 - f_test)
        for label, predicted in trained.within.items():
            metrics[f"within_gain:{label}"] = gaussian_gain(
                predicted, later_within, test.within_weight, noise
            )
            metrics[f"within_slope:{label}"] = calibration_slope(
                predicted, later_within, test.within_weight
            )
    return metrics


def stability(run: RunData, trained: Trained, test: Window, config: Config) -> dict[str, float]:
    """Agreement of each ranking with the same method fitted on the later window alone.

    Point estimates only: a bootstrap would have to refit on resampled events, and a
    duplicated event reads to the prior fits as independent evidence, which biases them.
    """

    later = train_methods(test, tuple(trained.scores))
    metrics: dict[str, float] = {}
    both = trained.window.population & test.population
    for name, s in trained.scores.items():
        metrics[f"stability:{name}"] = spearman(s, later.scores[name], both)
        best = set(top_k(s, run.card_order, config.top_k).tolist())
        later_best = set(top_k(later.scores[name], run.card_order, config.top_k).tolist())
        metrics[f"stability_top:{name}"] = (
            len(best & later_best) / config.top_k if later_best else math.nan
        )
    return metrics


def decile_tables(trained: Trained, test: Window) -> dict[str, NDArray[np.float64]]:
    """Per method and score decile: later excess points, games, within contrast, weight."""

    excess = test.points - (test.field_win_rate or 0.0) * test.games
    tables: dict[str, NDArray[np.float64]] = {}
    for name, s in trained.scores.items():
        known = np.isfinite(s)
        bucket = np.minimum((s[known] // (100 / DECILES)).astype(np.intp), DECILES - 1)
        table = np.zeros((DECILES, 4))
        for column, values in enumerate(
            (excess, test.games, test.within_contrast, test.within_weight)
        ):
            table[:, column] = np.bincount(bucket, weights=values[known], minlength=DECILES)
        tables[name] = table
    return tables


@dataclass
class SplitResult:
    split: Split
    fits: Fits
    metrics: dict[str, float]
    deciles: dict[str, NDArray[np.float64]]
    replicates: dict[str, Vector] = field(default_factory=dict)


def backtest_split(
    run: RunData, split: Split, config: Config, rng: np.random.Generator
) -> SplitResult:
    """Fit on the training events once; resample the test events to get intervals.

    The intervals are conditional on the training window: they say how sure the later
    data make us about these rankings, and the spread across cutoffs shows how much the
    rankings themselves move with the training data.
    """

    trained = train_methods(
        aggregate(run, split_weights(run, split.train_events, None)), methods_for(run)
    )
    test = aggregate(run, split_weights(run, split.test_events, None))
    targets = targets_for(trained, test, config)
    metrics = evaluate(run, trained, test, targets, config)
    result = SplitResult(
        split,
        trained.fits,
        {**metrics, **stability(run, trained, test, config)},
        decile_tables(trained, test),
    )
    draws: dict[str, list[float]] = {key: [] for key in metrics}
    for _ in range(config.replicates):
        resampled = aggregate(run, split_weights(run, split.test_events, rng))
        replicate = evaluate(run, trained, resampled, targets, config)
        for key, values in draws.items():
            values.append(replicate.get(key, math.nan))
    result.replicates = {key: np.asarray(values) for key, values in draws.items()}
    return result


# --- summaries ---------------------------------------------------------------------------


@dataclass(frozen=True)
class Estimate:
    point: float
    low: float
    high: float
    positive: float  # normal-approximation probability that the true value is above 0

    def as_dict(self) -> dict[str, float]:
        return {"point": self.point, "low": self.low, "high": self.high, "positive": self.positive}


def estimate(point: float, replicates: Vector) -> Estimate:
    finite = replicates[np.isfinite(replicates)]
    if finite.size == 0:
        return Estimate(point, math.nan, math.nan, math.nan)
    # The replicates' spread, not their location: their centre is biased toward 0.
    se = float(np.std(finite, ddof=1)) if finite.size > 1 else 0.0
    if se == 0.0:
        return Estimate(point, point, point, 1.0 if point > 0 else 0.0)
    positive = 0.5 * math.erfc(-point / (se * math.sqrt(2)))
    return Estimate(point, point - 1.96 * se, point + 1.96 * se, positive)


def _replicates(result: SplitResult, key: str) -> Vector:
    if key in result.replicates:
        return result.replicates[key]
    size = next((len(v) for v in result.replicates.values()), 0)
    return np.full(size, math.nan)


def _pool(points: Vector, replicates: Sequence[Vector]) -> Estimate:
    """Mean over cutoffs; each replicate's mean pairs the cutoffs' replicates by index.

    The cutoffs' replicates are independent resamples (their test windows do not overlap),
    so the index-wise mean is a draw of the mean over cutoffs.
    """

    if not np.isfinite(points).any():
        return Estimate(math.nan, math.nan, math.nan, math.nan)
    stacked = np.vstack(replicates) if replicates else np.empty((0, 0))
    with warnings.catch_warnings():
        warnings.simplefilter("ignore", category=RuntimeWarning)  # an all-NaN column
        means = np.nanmean(stacked, axis=0) if stacked.size else np.empty(0)
    return estimate(float(np.nanmean(points)), means)


def pooled(results: Sequence[SplitResult], key: str) -> Estimate:
    points = np.array([r.metrics.get(key, math.nan) for r in results])
    return _pool(points, [_replicates(r, key) for r in results])


def pooled_difference(results: Sequence[SplitResult], key_a: str, key_b: str) -> Estimate:
    points = np.array(
        [r.metrics.get(key_a, math.nan) - r.metrics.get(key_b, math.nan) for r in results]
    )
    return _pool(points, [_replicates(r, key_a) - _replicates(r, key_b) for r in results])


RANKING_METRICS = (
    ("spearman_field", "Spearman with the later field delta", 3),
    ("spearman_within", "Spearman with the later within-archetype delta", 3),
    ("top_field", f"later field delta of the top {Config.top_k}, points", 2),
    ("top_within", f"later within-archetype delta of the top {Config.top_k}, points", 2),
    ("stability", "Spearman with the same method fitted on the later window*", 3),
    ("stability_top", f"share of the top {Config.top_k} also in the later window's*", 2),
)


def fmt(value: float, digits: int) -> str:
    return "n/a" if not math.isfinite(value) else f"{value:+.{digits}f}"


def fmt_estimate(e: Estimate, digits: int) -> str:
    """The point estimate with its interval, or alone when it has none (stability)."""

    if not math.isfinite(e.point):
        return "n/a"
    if not math.isfinite(e.low):
        return fmt(e.point, digits)
    return f"{fmt(e.point, digits)} [{fmt(e.low, digits)}, {fmt(e.high, digits)}]"


def fmt_strength(prior: Prior) -> str:
    return "dropped" if prior.flat else f"{prior.strength:,.0f}"


def fmt_games(strength: float) -> str:
    return f"{strength:,.0f}" if math.isfinite(strength) else "dropped"


@dataclass
class CohortResult:
    run: RunData
    splits: list[SplitResult]
    rejected: list[str]
    seconds: float

    @property
    def methods(self) -> tuple[str, ...]:
        return methods_for(self.run)

    @property
    def contrasts(self) -> tuple[tuple[str, str], ...]:
        return tuple((a, b) for a, b in CONTRASTS if a in self.methods and b in self.methods)


def _table(header: Sequence[str], rows: Iterable[Sequence[str]]) -> list[str]:
    lines = ["| " + " | ".join(header) + " |", "| --- |" + " ---: |" * (len(header) - 1)]
    lines.extend("| " + " | ".join(row) + " |" for row in rows)
    return lines


def cohort_report(result: CohortResult, config: Config) -> list[str]:
    run, splits, methods = result.run, result.splits, result.methods
    lines = [
        f"## {run.format_name} ({run.window})",
        "",
        f"Run file `{run.path.name}`; {run.events:,} events, {run.deck_event.size:,} decks.",
    ]
    if result.rejected:
        lines.append(f"Cutoffs without enough data: {'; '.join(result.rejected)}.")
    if not splits:
        return [*lines, "", "No cutoff has enough decks on both sides; not backtested.", ""]

    lines.append("")
    lines.extend(
        _table(
            (
                "cutoff",
                "test window",
                "training decks",
                "test decks",
                "win prior",
                "top-cut prior",
                "within prior",
                "within prior, no commanders",
            ),
            (
                (
                    r.split.cutoff.isoformat(),
                    f"{r.split.test_starts} to {r.split.test_ends}",
                    f"{r.split.train_decks:,}",
                    f"{r.split.test_decks:,}",
                    fmt_strength(r.fits.win_rate),
                    fmt_strength(r.fits.top_cut),
                    fmt_games(r.fits.within),
                    fmt_games(r.fits.within_no_commanders),
                )
                for r in splits
            ),
        )
    )

    lines.extend(
        [
            "",
            f"Ranking metrics, mean over {len(splits)} cutoff(s), with a 95% interval from"
            f" {config.replicates} resamples of the test events (* point estimate only):",
            "",
        ]
    )
    lines.extend(
        _table(
            ("metric", *(METHOD_LABELS[m] for m in methods)),
            (
                (label, *(fmt_estimate(pooled(splits, f"{key}:{m}"), digits) for m in methods))
                for key, label, digits in RANKING_METRICS
            ),
        )
    )

    def difference(key: str, a: str, b: str, digits: int) -> str:
        e = pooled_difference(splits, f"{key}:{a}", f"{key}:{b}")
        if math.isfinite(e.low):
            return f"{fmt_estimate(e, digits)} ({e.positive:.2f})"
        return fmt_estimate(e, digits)

    lines.extend(["", "Paired differences (probability above 0 in parentheses):", ""])
    lines.extend(
        _table(
            ("metric", *(f"{a} − {b}" for a, b in result.contrasts)),
            (
                (label, *(difference(key, a, b, digits) for a, b in result.contrasts))
                for key, label, digits in RANKING_METRICS
            ),
        )
    )

    components = sorted(
        {k.split(":", 1)[1] for r in splits for k in r.metrics if k.startswith("component_field:")}
    )
    lines.extend(["", "Each component ranked on its own, Spearman with later results:", ""])
    lines.extend(
        _table(
            ("component", "later field delta", "later within-archetype delta"),
            (
                (
                    label,
                    fmt_estimate(pooled(splits, f"component_field:{label}"), 3),
                    fmt_estimate(pooled(splits, f"component_within:{label}"), 3),
                )
                for label in components
            ),
        )
    )

    lines.extend(
        [
            "",
            "Components as predictions of the later window: log-likelihood gain per 1,000 later"
            " games (or known top-cut results) over predicting the later field rate for every"
            " card, and the calibration slope of later on predicted deltas (1 = calibrated,"
            " below 1 = too little shrinkage):",
            "",
        ]
    )
    rows = []
    for prefix, a, label in (
        ("win_gain", "60", "win rate: log-likelihood gain"),
        ("win_slope", "60", "win rate: calibration slope"),
        ("cut_gain", "20", "top-cut rate: log-likelihood gain"),
        ("cut_slope", "20", "top-cut rate: calibration slope"),
    ):
        rows.append(
            (
                label,
                fmt_estimate(pooled(splits, f"{prefix}:{a}"), 3),
                fmt_estimate(pooled(splits, f"{prefix}:fitted"), 3),
                fmt_estimate(pooled_difference(splits, f"{prefix}:fitted", f"{prefix}:{a}"), 3),
                fmt_estimate(pooled(splits, f"{prefix}:capped"), 3),
                fmt_estimate(pooled_difference(splits, f"{prefix}:capped", f"{prefix}:{a}"), 3),
            )
        )
    header = ("component", "v1 prior", "fitted prior", "fitted − v1", "capped prior", "capped − v1")
    lines.extend(_table(header, rows))
    within_labels = ("raw", "fitted", "fitted-nc") if "v2-nc" in methods else ("raw", "fitted")
    lines.append("")
    lines.extend(
        _table(
            (
                "within-archetype delta",
                "unshrunk",
                "fitted shrinkage",
                *(("fitted, no commanders",) if "v2-nc" in methods else ()),
            ),
            (
                (label, *(fmt_estimate(pooled(splits, f"{prefix}:{x}"), 3) for x in within_labels))
                for prefix, label in (
                    ("within_gain", "log-likelihood gain"),
                    ("within_slope", "calibration slope"),
                )
            ),
        )
    )

    grid = [(s, pooled(splits, f"win_grid:{s:g}")) for s in PRIOR_GRID]
    if any(math.isfinite(e.point) for _, e in grid):
        lines.extend(["", "Win-rate prior strength against held-out log-likelihood gain:", ""])
        lines.extend(
            _table(
                ("prior games", *(f"{s:g}" for s, _ in grid)),
                [("gain per 1,000 later games", *(fmt(e.point, 3) for _, e in grid))],
            )
        )

    lines.extend(
        [
            "",
            "Later results by score decile, pooled over cutoffs"
            " (field delta / within-archetype delta, points):",
            "",
        ]
    )
    tables = {m: np.sum([r.deciles[m] for r in splits], axis=0) for m in methods}

    def cell(m: str, decile: int) -> str:
        excess, games, contrast, weight = tables[m][decile]
        field_cell = fmt(100 * excess / games, 2) if games > 0 else "n/a"
        within_cell = fmt(100 * contrast / weight, 2) if weight > 0 else "n/a"
        return f"{field_cell} / {within_cell}"

    lines.extend(
        _table(
            ("score", *(METHOD_LABELS[m] for m in methods)),
            (
                (f"{10 * d}-{10 * d + 10}", *(cell(m, d) for m in methods))
                for d in range(DECILES - 1, -1, -1)
            ),
        )
    )
    lines.extend(["", f"_{result.seconds:,.0f} s._", ""])
    return lines


SUMMARY_COLUMNS = (
    ("spearman_field", "v1-fitted", "v1", "field ρ, v1-fitted − v1"),
    ("spearman_field", "v1-capped", "v1", "field ρ, v1-capped − v1"),
    ("spearman_field", "v2", "v1", "field ρ, v2 − v1"),
    ("spearman_within", "v2", "v1", "within ρ, v2 − v1"),
    ("spearman_within", "v2-nc", "v2", "within ρ, v2-nc − v2"),
)


def summary_table(results: Sequence[CohortResult]) -> list[str]:
    def cell(result: CohortResult, key: str, a: str, b: str) -> str:
        if not result.splits or a not in result.methods or b not in result.methods:
            return "n/a"
        return fmt_estimate(pooled_difference(result.splits, f"{key}:{a}", f"{key}:{b}"), 3)

    return _table(
        ("format", "cutoffs", *(label for *_, label in SUMMARY_COLUMNS)),
        (
            (
                result.run.format_name,
                str(len(result.splits)),
                *(cell(result, key, a, b) for key, a, b, _ in SUMMARY_COLUMNS),
            )
            for result in results
        ),
    )


def to_json(results: Sequence[CohortResult]) -> dict[str, object]:
    out: dict[str, object] = {}
    for result in results:
        keys = sorted({k for r in result.splits for k in r.metrics})
        out[result.run.format_name] = {
            "run": result.run.path.name,
            "window": result.run.window,
            "rejected_cutoffs": result.rejected,
            "cutoffs": [
                {
                    "cutoff": r.split.cutoff.isoformat(),
                    "test": [r.split.test_starts.isoformat(), r.split.test_ends.isoformat()],
                    "train_decks": r.split.train_decks,
                    "test_decks": r.split.test_decks,
                    "fits": {
                        "win_rate": [r.fits.win_rate.strength, r.fits.win_rate.flat],
                        "top_cut": [r.fits.top_cut.strength, r.fits.top_cut.flat],
                        "within": _finite_or_none(r.fits.within),
                        "within_no_commanders": _finite_or_none(r.fits.within_no_commanders),
                    },
                    "metrics": {
                        k: estimate(r.metrics[k], _replicates(r, k)).as_dict() for k in r.metrics
                    },
                }
                for r in result.splits
            ],
            "pooled": {k: pooled(result.splits, k).as_dict() for k in keys},
            "differences": {
                f"{key}:{a}-{b}": pooled_difference(
                    result.splits, f"{key}:{a}", f"{key}:{b}"
                ).as_dict()
                for key, _, _ in RANKING_METRICS
                for a, b in result.contrasts
            },
        }
    return out


def _finite_or_none(value: float) -> float | None:
    return value if math.isfinite(value) else None


# --- the whole-window check --------------------------------------------------------------


def check_v1(run: RunData) -> str:
    """Recompute v1 over the whole window and compare it with the published scores."""

    window = aggregate(run, np.ones(run.events))
    scores = score_v1(window, fit_window(window))
    published = np.array([run.published_v1.get(card_id, math.nan) for card_id in run.card_ids])
    both = np.isfinite(published) & np.isfinite(scores)
    rho = spearman(scores, published, both)
    gap = float(np.max(np.abs(scores[both] - published[both]))) if both.any() else math.nan
    best_ours = set(top_k(scores, run.card_order, 50).tolist())
    best_published = set(top_k(published, run.card_order, 50).tolist())
    return (
        f"- {run.format_name}: Spearman {rho:.4f}; largest score gap {gap:.3f}; "
        f"top 50 overlap {len(best_ours & best_published)}/50"
    )


# --- driver ------------------------------------------------------------------------------


@dataclass(frozen=True)
class RunHeader:
    path: Path
    format_name: str
    window: tuple[str, str]
    decks: int


def read_header(path: Path) -> RunHeader | None:
    """The cohort rules of a run file with a deck list, streamed; None for any other file.

    The EDH run is over 100 MB and only its header matters here. Keys are written in
    sorted order, so the top-level ``decks`` array follows ``cohort``.
    """

    import ijson

    rules: dict[str, str] = {}
    decks = 0
    with path.open("rb") as handle:
        for prefix, event, value in ijson.parse(handle):
            if prefix.startswith("cohort.rules.") and event in ("string", "number"):
                rules[prefix.rsplit(".", 1)[1]] = str(value)
            elif prefix == "cohort.performance.record.decks" and event == "number":
                decks = int(value)
            elif prefix == "decks" and event == "start_array":
                if "format_name" not in rules:
                    return None
                window = (rules.get("starts_on", ""), rules.get("ends_before", ""))
                return RunHeader(path, rules["format_name"], window, decks)
    return None


def latest_runs(paths: Iterable[Path]) -> list[RunHeader]:
    """The newest run file with a deck list per (format, window), largest cohorts first."""

    files: list[Path] = []
    for path in paths:
        files.extend(sorted(path.glob("scores-*.json")) if path.is_dir() else [path])
    chosen: dict[tuple[str, tuple[str, str]], RunHeader] = {}
    for path in sorted(files, key=lambda p: -p.stat().st_mtime):
        header = read_header(path)
        if header is not None:
            chosen.setdefault((header.format_name, header.window), header)
    return sorted(chosen.values(), key=lambda header: -header.decks)


def run_cohort(path: Path, config: Config, log: Callable[[str], None]) -> CohortResult:
    started = time.perf_counter()
    run = load_run(path)
    splits, rejected = plan_splits(run, config)
    log(f"{run.format_name}: {len(splits)} cutoff(s), {len(rejected)} rejected")
    rng = np.random.default_rng([config.seed, len(run.card_ids), run.deck_event.size])
    results = []
    for split in splits:
        split_started = time.perf_counter()
        results.append(backtest_split(run, split, config, rng))
        log(f"  {split.cutoff}: {time.perf_counter() - split_started:,.0f} s")
    return CohortResult(run, results, rejected, time.perf_counter() - started)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("paths", nargs="+", type=Path, help="run files or directories of runs")
    parser.add_argument("--horizon-months", type=int, default=Config.horizon_months)
    parser.add_argument("--gap-days", type=int, default=Config.gap_days)
    parser.add_argument("--min-train-decks", type=int, default=Config.min_train_decks)
    parser.add_argument("--min-test-decks", type=int, default=Config.min_test_decks)
    parser.add_argument("--replicates", type=int, default=Config.replicates)
    parser.add_argument("--seed", type=int, default=Config.seed)
    parser.add_argument("--format", action="append", help="only these format names")
    parser.add_argument("--check-v1", action="store_true", help="validate v1 on whole windows")
    parser.add_argument("--out", type=Path, help="write the Markdown report here")
    parser.add_argument("--json", type=Path, help="write every estimate here")
    args = parser.parse_args(argv)
    config = Config(
        horizon_months=args.horizon_months,
        gap_days=args.gap_days,
        min_train_decks=args.min_train_decks,
        min_test_decks=args.min_test_decks,
        replicates=args.replicates,
        seed=args.seed,
    )
    sys.stdout.reconfigure(encoding="utf-8")  # type: ignore[union-attr]

    def log(message: str) -> None:
        print(message, file=sys.stderr, flush=True)

    headers = latest_runs(args.paths)
    if args.format:
        headers = [h for h in headers if h.format_name in set(args.format)]
    paths = [header.path for header in headers]
    if args.check_v1:
        for path in paths:
            print(check_v1(load_run(path)), flush=True)
        return 0

    results = [run_cohort(path, config, log) for path in paths]
    lines = [
        "# Constructed score v2: temporal backtest",
        "",
        f"Horizon {config.horizon_months} months, gap {config.gap_days} days, at least "
        f"{config.min_train_decks} training and {config.min_test_decks} test decks per cutoff; "
        f"{config.replicates} event-cluster bootstrap replicates, seed {config.seed}.",
        "",
        "Differences in Spearman correlation with later results, mean over cutoffs:",
        "",
        *summary_table(results),
        "",
    ]
    for result in results:
        lines.extend(cohort_report(result, config))
    text = "\n".join(lines) + "\n"
    sys.stdout.write(text)
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    if args.json:
        args.json.write_text(json.dumps(to_json(results), indent=1) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

"""The Constructed v2 backtest: numerics, methods, and that nothing leaks across the cutoff."""

from __future__ import annotations

import json
import math
import os
import sys
from datetime import date, timedelta
from pathlib import Path
from typing import Any

import numpy as np
import pytest

SCRIPTS = Path(__file__).resolve().parents[2] / "scripts"
sys.path.insert(0, str(SCRIPTS))
import backtest_constructed_v2 as bt  # noqa: E402
import prototype_constructed_v2 as proto  # noqa: E402

START = date(2025, 7, 1)


# --- a synthetic run file ----------------------------------------------------------------


def deck(
    event: str,
    archetype: str | None,
    record: tuple[int, int, int] | None,
    cards: list[str],
    made_top_cut: bool | None = None,
    commanders: list[str] | None = None,
) -> dict[str, Any]:
    return {
        "event": event,
        "archetype": archetype,
        "record": None
        if record is None
        else dict(zip(("wins", "losses", "draws"), record, strict=True)),
        "cards": cards,
        "made_top_cut": made_top_cut,
        "commanders": commanders or [],
    }


def run_doc(
    decks: list[dict[str, Any]],
    event_dates: dict[str, date],
    players_per_game: int = 2,
    format_name: str = "Synthetic",
) -> dict[str, Any]:
    """A run file in the published shape, holding exactly the fields the scripts read."""

    points = games = cut_made = cut_known = 0.0
    positions: dict[str, list[int]] = {}
    for position, d in enumerate(decks):
        if d["record"] is not None:
            w, lo, dr = (d["record"][k] for k in ("wins", "losses", "draws"))
            points += w + dr / players_per_game
            games += w + lo + dr
        if d["made_top_cut"] is not None:
            cut_known += 1
            cut_made += 1 if d["made_top_cut"] else 0
        for card in [*d["cards"], "basic-land"]:
            positions.setdefault(card, []).append(position)
    cards = []
    for card, where in sorted(positions.items()):
        known = [decks[p]["made_top_cut"] for p in where if decks[p]["made_top_cut"] is not None]
        cards.append(
            {
                "oracle_id": card,
                "name": card.title(),
                "scored": card != "basic-land",
                "decks": where,
                "deck_count": len(where),
                "top_cut_count": sum(known) if known else None,
                "top_cut_known_decks": len(known),
            }
        )
    return {
        "cohort": {
            "rules": {
                "format_name": format_name,
                "starts_on": START.isoformat(),
                "ends_before": "2026-10-01",
                "players_per_game": players_per_game,
            },
            "performance": {
                "players_per_game": players_per_game,
                "win_rate": points / games,
                "top_cut_rate": cut_made / cut_known if cut_known else None,
                "record": {"decks": len(decks)},
            },
            "events": [
                {"source_event_id": e, "occurred_on": d.isoformat()} for e, d in event_dates.items()
            ],
        },
        "cards": cards,
        "decks": [
            {
                "archetype": d["archetype"],
                "commanders": d["commanders"],
                "made_top_cut": d["made_top_cut"],
                "record": d["record"],
                "source_deck_id": f"{d['event']}#{i}",
                "source_event_id": d["event"],
            }
            for i, d in enumerate(decks)
        ],
        "runs": [],
    }


def synthetic(
    seed: int = 7, events: int = 40, decks_per_event: int = 16, n_cards: int = 90
) -> tuple[list[dict[str, Any]], dict[str, date]]:
    """Decks whose results depend on their archetype and on the cards they play."""

    rng = np.random.default_rng(seed)
    cards = [f"c{i:03d}" for i in range(n_cards)]
    strength = {c: float(rng.normal(0, 0.06)) for c in cards}
    archetypes = {
        f"arch{a}": [str(c) for c in rng.choice(cards, 20, replace=False)] for a in range(5)
    }
    arch_strength = {a: float(rng.normal(0, 0.04)) for a in archetypes}
    event_dates = {f"e{e:02d}": START + timedelta(days=11 * e) for e in range(events)}
    decks: list[dict[str, Any]] = []
    for e, event in enumerate(event_dates):
        for _ in range(decks_per_event):
            archetype = str(rng.choice(sorted(archetypes)))
            played = [c for c in archetypes[archetype] if rng.random() < 0.8]
            played += [c for c in cards if c not in archetypes[archetype] and rng.random() < 0.06]
            played = sorted(set(played)) or [cards[0]]
            edge = arch_strength[archetype] + sum(strength[c] for c in played) / len(played)
            p = min(max(0.5 + edge, 0.05), 0.95)
            n = int(rng.integers(3, 9))
            wins = int(rng.binomial(n, p))
            draws = 1 if rng.random() < 0.1 and wins < n else 0
            record = None if rng.random() < 0.05 else (wins, n - wins - draws, draws)
            cut = None if e % 5 == 0 else wins >= n - 1
            decks.append(
                deck(event, archetype if rng.random() < 0.95 else None, record, played, cut)
            )
    return decks, event_dates


def write(tmp_path: Path, doc: dict[str, Any], name: str = "scores-a.json") -> Path:
    path = tmp_path / name
    path.write_text(json.dumps(doc, sort_keys=True), encoding="utf-8")
    return path


@pytest.fixture(scope="module")
def run_path(tmp_path_factory: pytest.TempPathFactory) -> Path:
    decks, event_dates = synthetic()
    return write(tmp_path_factory.mktemp("run"), run_doc(decks, event_dates))


def whole(run: bt.RunData) -> bt.Window:
    return bt.aggregate(run, np.ones(run.events))


# --- numerics ----------------------------------------------------------------------------


def test_lgamma_matches_the_standard_library_from_tiny_to_huge_arguments() -> None:
    xs = np.concatenate([np.geomspace(1e-3, 1e6, 400), [0.5, 1.0, 1.5, 2.0, 3.25, 60.0]])
    expected = np.array([math.lgamma(x) for x in xs])
    assert np.allclose(bt.lgamma(xs), expected, rtol=1e-12, atol=1e-11)


def test_the_vectorised_strength_fit_recovers_a_known_prior_as_the_prototype_does() -> None:
    rng = np.random.default_rng(3)
    mean, true_k = 0.5, 60.0
    trials = rng.integers(5, 200, size=3000).astype(float)
    rates = rng.beta(true_k * mean, true_k * (1 - mean), size=trials.size)
    successes = rng.binomial(trials.astype(int), rates).astype(float)
    fitted = bt.fit_strength(successes, trials, mean)
    reference, reference_flat = proto.fit_beta_binomial_strength(
        zip(successes.tolist(), trials.tolist(), strict=True), mean
    )
    assert not fitted.flat
    assert not reference_flat
    assert fitted.strength == pytest.approx(reference, rel=1e-3)
    assert 40 < fitted.strength < 90


def test_a_spread_narrower_than_binomial_noise_drops_the_component() -> None:
    # Every card at its nearest integer to half: less spread than coin flips would give.
    rng = np.random.default_rng(4)
    trials = rng.integers(5, 50, size=2000).astype(float)
    successes = np.floor(trials / 2)
    assert bt.fit_strength(successes, trials, 0.5).flat
    assert bt.fit_strength(successes[:0], trials[:0], 0.5).flat
    assert bt.fit_strength(successes, trials, None).flat


def test_the_random_effects_variance_matches_the_prototype() -> None:
    rng = np.random.default_rng(5)
    variances = rng.uniform(0.0005, 0.01, size=500)
    deltas = rng.normal(0, np.sqrt(0.002 + variances))
    expected = proto.fit_random_effects_variance(
        zip(deltas.tolist(), variances.tolist(), strict=True)
    )
    assert bt.fit_tau2(deltas, variances) == pytest.approx(expected, rel=1e-3)
    assert bt.fit_tau2(rng.normal(0, np.sqrt(variances)) * 0.2, variances) == 0.0


def test_percentiles_share_tied_ranks_exactly_as_the_prototype() -> None:
    values = np.array([3.0, 1.0, 3.0, 2.0, np.nan, 3.0, 0.5])
    mask = np.isfinite(values)
    expected = proto.percentiles({str(i): v for i, v in enumerate(values) if math.isfinite(v)})
    ranks = bt.percentile_ranks(values, mask)
    assert math.isnan(ranks[4])
    for i, value in expected.items():
        assert ranks[int(i)] == pytest.approx(value)


def test_spearman_is_one_for_a_monotone_relation_and_undefined_below_three_cards() -> None:
    a = np.array([1.0, 2.0, 3.0, 4.0, 5.0])
    assert bt.spearman(a, a**3, np.ones(5, bool)) == pytest.approx(1.0)
    assert bt.spearman(a, -a, np.ones(5, bool)) == pytest.approx(-1.0)
    assert math.isnan(bt.spearman(a, a, np.array([True, True, False, False, False])))


# --- the methods -------------------------------------------------------------------------


def test_the_methods_reproduce_the_prototype_on_the_whole_window(run_path: Path) -> None:
    cohort = proto.load_cohort(run_path)
    fit = proto.fit_priors(cohort)
    run = bt.load_run(run_path)
    window = whole(run)
    fits = bt.fit_window(window)

    assert window.field_win_rate == pytest.approx(cohort.field_win_rate, rel=1e-12)
    assert fits.win_rate.strength == pytest.approx(fit.win_rate_strength, rel=1e-3)
    assert fits.win_rate.flat == fit.win_rate_flat
    assert fits.top_cut.flat == fit.top_cut_flat
    if not fit.top_cut_flat:
        assert fits.top_cut.strength == pytest.approx(fit.top_cut_strength, rel=1e-3)
    assert math.isfinite(fits.within) == math.isfinite(fit.within_strength)

    for ours, theirs in (
        (bt.score_v1(window, fits), proto.score_v1(cohort)),
        (bt.score_v1_fitted(window, fits), proto.score_v1_fitted(cohort, fit)),
        (bt.score_v2(window, fits), proto.score_v2(cohort, fit)),
    ):
        reference = np.array([theirs.get(card_id, np.nan) for card_id in run.card_ids])
        assert np.array_equal(np.isfinite(ours), np.isfinite(reference))
        assert bt.spearman(ours, reference, np.isfinite(reference)) > 0.9999
        assert np.nanmax(np.abs(ours - reference)) < 0.5  # at most a near-tie swapped


def test_unscored_cards_stay_out_of_the_population(run_path: Path) -> None:
    run = bt.load_run(run_path)
    assert "basic-land" not in run.card_ids
    assert run.cards == len(proto.load_cohort(run_path).cards)


def test_the_within_archetype_contrast_is_leave_one_out_and_precision_weighted(
    tmp_path: Path,
) -> None:
    # Archetype A: two decks with X (3-1, 2-2) and one without (1-3). Archetype B plays X
    # in every deck, so it offers no contrast. 2 players per game, no draws.
    decks = [
        deck("e1", "A", (3, 1, 0), ["x", "y"]),
        deck("e1", "A", (2, 2, 0), ["x"]),
        deck("e1", "A", (1, 3, 0), ["y"]),
        deck("e1", "B", (4, 0, 0), ["x"]),
        deck("e1", "B", (0, 4, 0), ["x", "y"]),
    ]
    run = bt.load_run(write(tmp_path, run_doc(decks, {"e1": START})))
    x = run.card_ids.index("x")
    window = whole(run)
    with_x, without_x = 5 / 8, 1 / 4
    weight = 8 * 4 / (8 + 4)
    assert window.within_weight[x] == pytest.approx(weight)
    assert window.within_contrast[x] == pytest.approx(weight * (with_x - without_x))

    # Counting the event twice doubles both sides of the contrast: w doubles, d does not.
    doubled = bt.aggregate(run, np.array([2.0]))
    assert doubled.within_weight[x] == pytest.approx(2 * weight)
    assert doubled.within_contrast[x] / doubled.within_weight[x] == pytest.approx(
        with_x - without_x
    )


def test_commanders_leave_the_within_component_only_in_v2_nc(tmp_path: Path) -> None:
    # "k" is the commander of archetype K and also played in the 99 of archetype J, where
    # some decks do without it: it has a contrast, which v2 uses and v2-nc does not.
    decks = []
    for i in range(40):
        decks.append(deck("e1", "K", (1, 3, 0), ["k", "a"], commanders=["k"]))
        cards = ["j", "a"] + (["k"] if i % 2 else [])
        decks.append(deck("e1", "J", (2, 2, 0) if i % 2 else (1, 3, 0), cards, commanders=["j"]))
    run = bt.load_run(write(tmp_path, run_doc(decks, {"e1": START}, players_per_game=4)))
    window = whole(run)
    k = run.card_ids.index("k")
    assert window.commander_decks[k] == 40
    assert bt.within_eligible(window, exclude_commanders=False)[k]
    assert not bt.within_eligible(window, exclude_commanders=True)[k]
    assert math.isnan(bt.within_delta(window, 100.0, exclude_commanders=True)[k])
    assert bt.methods_for(run) == bt.METHODS


def test_runs_without_commanders_do_not_report_v2_nc(run_path: Path) -> None:
    assert "v2-nc" not in bt.methods_for(bt.load_run(run_path))


# --- splits and leakage ------------------------------------------------------------------


def test_cutoffs_split_the_events_by_date_with_the_gap_and_horizon(run_path: Path) -> None:
    run = bt.load_run(run_path)
    config = bt.Config(min_train_decks=50, min_test_decks=50, gap_days=7)
    splits, rejected = bt.plan_splits(run, config)
    assert splits
    for split in splits:
        assert split.cutoff.day == 1
        assert split.cutoff.month in (1, 4, 7, 10)
        train_dates = [run.event_dates[e] for e in split.train_events]
        test_dates = [run.event_dates[e] for e in split.test_events]
        assert max(train_dates) < split.cutoff
        assert min(test_dates) >= split.cutoff + timedelta(days=7)
        assert max(test_dates) < bt.add_months(split.cutoff, 3)
        assert not set(split.train_events) & set(split.test_events)
    # The first quarter has no earlier events to train on.
    strict = bt.Config(min_train_decks=10_000)
    assert not bt.plan_splits(run, strict)[0]
    assert len(bt.plan_splits(run, strict)[1]) == len(splits) + len(rejected)


def test_months_are_added_across_year_ends() -> None:
    assert bt.add_months(date(2025, 11, 1), 3) == date(2026, 2, 1)
    assert bt.add_months(date(2025, 1, 1), 12) == date(2026, 1, 1)


def test_nothing_after_the_cutoff_reaches_the_training_fit(tmp_path: Path) -> None:
    decks, event_dates = synthetic(seed=11)
    cutoff = date(2026, 1, 1)
    later = {e for e, d in event_dates.items() if d >= cutoff}
    # Rewrite every later deck: other results, other cards, other archetypes, no top cut.
    rng = np.random.default_rng(0)
    changed = [
        {
            **d,
            "record": {"wins": int(rng.integers(10)), "losses": int(rng.integers(10)), "draws": 0},
            "cards": sorted(str(c) for c in rng.choice([f"c{i:03d}" for i in range(90)], 30)),
            "archetype": "intruder",
            "made_top_cut": None,
        }
        if d["event"] in later
        else d
        for d in decks
    ]
    original = bt.load_run(write(tmp_path, run_doc(decks, event_dates), "scores-a.json"))
    rewritten = bt.load_run(write(tmp_path, run_doc(changed, event_dates), "scores-b.json"))
    config = bt.Config(min_train_decks=50, min_test_decks=50)
    (split_a,) = [s for s in bt.plan_splits(original, config)[0] if s.cutoff == cutoff]
    (split_b,) = [s for s in bt.plan_splits(rewritten, config)[0] if s.cutoff == cutoff]

    def trained(run: bt.RunData, split: bt.Split) -> bt.Trained:
        window = bt.aggregate(run, bt.split_weights(run, split.train_events, None))
        return bt.train_methods(window, bt.METHODS)

    a, b = trained(original, split_a), trained(rewritten, split_b)
    assert a.fits == b.fits
    for name in bt.METHODS:
        by_card_a = dict(zip(original.card_ids, a.scores[name].tolist(), strict=True))
        by_card_b = dict(zip(rewritten.card_ids, b.scores[name].tolist(), strict=True))
        seen = {c for c, v in by_card_a.items() if math.isfinite(v)}
        assert seen == {c for c, v in by_card_b.items() if math.isfinite(v)}
        assert all(by_card_a[c] == by_card_b[c] for c in seen)


def test_a_bootstrap_resample_redraws_only_the_split_events(run_path: Path) -> None:
    run = bt.load_run(run_path)
    events = np.array([2, 3, 5, 8, 13], dtype=np.intp)
    weights = bt.split_weights(run, events, np.random.default_rng(1))
    assert weights.sum() == events.size
    assert np.all(weights[np.setdiff1d(np.arange(run.events), events)] == 0)
    assert np.all(weights == np.round(weights))
    plain = bt.split_weights(run, events, None)
    assert plain.sum() == events.size
    assert set(np.flatnonzero(plain)) == set(events)


# --- metrics -----------------------------------------------------------------------------


def test_held_out_gain_is_zero_for_the_field_and_positive_for_the_truth() -> None:
    trials = np.array([100.0, 100.0, 100.0])
    successes = np.array([70.0, 50.0, 30.0])
    field_rate = 0.5
    assert bt.binomial_gain(successes, trials, np.full(3, 0.5), field_rate) == pytest.approx(0)
    assert bt.binomial_gain(successes, trials, successes / trials, field_rate) > 0
    assert bt.binomial_gain(successes, trials, 1 - successes / trials, field_rate) < 0
    assert math.isnan(bt.binomial_gain(successes, trials * 0, successes, field_rate))


def test_the_calibration_slope_reads_over_and_under_shrinkage() -> None:
    predicted = np.array([0.02, -0.01, 0.04, np.nan])
    weight = np.array([10.0, 20.0, 5.0, 8.0])
    assert bt.calibration_slope(predicted, predicted, weight) == pytest.approx(1.0)
    assert bt.calibration_slope(predicted, predicted / 2, weight) == pytest.approx(0.5)
    assert math.isnan(bt.calibration_slope(np.zeros(4), predicted, weight))


def test_the_gaussian_gain_rewards_predicting_the_observed_contrast() -> None:
    observed = np.array([0.03, -0.02, 0.01])
    weight = np.array([50.0, 80.0, 20.0])
    noise = 0.25
    assert bt.gaussian_gain(np.zeros(3), observed, weight, noise) == pytest.approx(0.0)
    best = bt.gaussian_gain(observed, observed, weight, noise)
    assert best == pytest.approx(1000 * float(np.sum(weight * observed**2)) / (2 * noise * 150))
    assert bt.gaussian_gain(-observed, observed, weight, noise) < 0


def test_top_k_breaks_ties_by_card_id_and_skips_unscored_cards() -> None:
    scores = np.array([50.0, 90.0, np.nan, 90.0, 10.0])
    order = np.array([4, 3, 0, 1, 2], dtype=np.intp)  # card 3 sorts before card 1
    assert bt.top_k(scores, order, 3).tolist() == [3, 1, 0]


# --- the whole backtest ------------------------------------------------------------------


def test_a_split_backtest_is_deterministic_and_its_intervals_bracket_the_point(
    run_path: Path,
) -> None:
    run = bt.load_run(run_path)
    config = bt.Config(min_train_decks=50, min_test_decks=50, replicates=30, min_test_games=10)
    split = bt.plan_splits(run, config)[0][-1]
    first = bt.backtest_split(run, split, config, np.random.default_rng(9))
    second = bt.backtest_split(run, split, config, np.random.default_rng(9))
    assert first.metrics == second.metrics
    for key, draws in first.replicates.items():
        assert np.array_equal(draws, second.replicates[key], equal_nan=True)
    # A ranking metric resampled over test events lands around its point estimate.
    for name in bt.methods_for(run):
        e = bt.estimate(
            first.metrics[f"spearman_field:{name}"],
            first.replicates[f"spearman_field:{name}"],
        )
        assert e.low <= e.point <= e.high
    assert "stability:v1" in first.metrics
    assert "stability:v1" not in first.replicates
    assert set(first.deciles) == set(bt.methods_for(run))


def test_the_command_line_writes_the_report_and_every_estimate(
    run_path: Path, tmp_path: Path
) -> None:
    out, numbers = tmp_path / "report.md", tmp_path / "numbers.json"
    bt.main(
        [
            str(run_path),
            "--replicates",
            "3",
            "--min-train-decks",
            "50",
            "--min-test-decks",
            "50",
            "--out",
            str(out),
            "--json",
            str(numbers),
        ]
    )
    text = out.read_text(encoding="utf-8")
    assert "## Synthetic" in text
    assert "Paired differences" in text
    data = json.loads(numbers.read_text(encoding="utf-8"))
    assert data["Synthetic"]["cutoffs"]
    assert "spearman_field:v2-v1" in data["Synthetic"]["differences"]


def test_only_the_newest_run_with_a_deck_list_is_kept_per_cohort(tmp_path: Path) -> None:
    decks, event_dates = synthetic(events=4, decks_per_event=4)
    older = write(tmp_path, run_doc(decks, event_dates), "scores-old.json")
    newer = write(tmp_path, run_doc(decks, event_dates), "scores-new.json")
    no_decks = run_doc(decks, event_dates, format_name="Other")
    del no_decks["decks"]
    write(tmp_path, no_decks, "scores-nodecks.json")
    older_time = newer.stat().st_mtime - 100
    os.utime(older, (older_time, older_time))
    headers = bt.latest_runs([tmp_path])
    assert [h.path.name for h in headers] == ["scores-new.json"]
    assert headers[0].format_name == "Synthetic"
    assert bt.read_header(tmp_path / "scores-nodecks.json") is None


def test_the_capped_variant_keeps_a_component_the_gate_would_drop(run_path: Path) -> None:
    from dataclasses import replace

    window = whole(bt.load_run(run_path))
    flat = replace(
        bt.fit_window(window),
        win_rate=bt.Prior(proto.PRIOR_UPPER_BOUND, True),
        top_cut=bt.Prior(proto.PRIOR_UPPER_BOUND, True),
    )
    expected = bt.blend(
        (
            (proto.V1_WEIGHTS[0], bt.field_delta(window, bt.PRIOR_CAP)),
            (proto.V1_WEIGHTS[1], bt.cut_lift(window, bt.PRIOR_CAP)),
            (proto.V1_WEIGHTS[2], bt.share(window)),
        ),
        window.population,
    )
    capped = bt.score_v1_capped(window, flat)
    assert np.array_equal(capped, expected, equal_nan=True)
    # The gated variant ranks by share alone here, so the two must differ.
    assert not np.array_equal(capped, bt.score_v1_fitted(window, flat), equal_nan=True)

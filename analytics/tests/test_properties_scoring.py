"""Properties of the score methods over generated features (SYNTHETIC data).

Each test states an invariant from the measurement contract or a method's docstring
and checks it over the profile's example budget (see conftest.py).
"""

from dataclasses import replace

import pytest
from hypothesis import assume, given
from hypothesis import strategies as st
from property_strategies import (
    CONTEXT,
    OBSERVATION_FIELDS,
    card_features,
    known_observations,
    scoring_inputs,
    unit,
)

from mtg_scorer.features import FeatureObservation
from mtg_scorer.scoring import (
    ConstructedMethod,
    FormatGrades,
    HiddenGemMethod,
    MaxRatioConfig,
    MaxRatioMethod,
    OverallMethod,
    ScoringInput,
    SignatureMethod,
    score_card,
)
from mtg_scorer.scoring.base import percentiles
from mtg_scorer.scoring.foundation import DEFAULT_CONFIG

# Rounding to one decimal moves a value by at most half a step.
HALF_STEP = 0.05 + 1e-9
STAPLE_FEATURES = {
    "incidence": DEFAULT_CONFIG.staple_incidence,
    "deck_family_breadth": DEFAULT_CONFIG.staple_deck_family_breadth,
    "format_era_breadth": DEFAULT_CONFIG.staple_format_era_breadth,
    "competitive_proof": DEFAULT_CONFIG.staple_competitive_proof,
    "commitment": DEFAULT_CONFIG.staple_commitment,
}
EVIDENCE_COUNTS = ("deck_count", "event_count", "full_field_match_count")
PERCENTILE_METHODS = (ConstructedMethod(), SignatureMethod(), HiddenGemMethod())


def by_card(run):
    return {score.card_id: dict(score.values) for score in run.scores}


# --- Foundation: score_card ------------------------------------------------------------


@given(card_features())
def test_every_foundation_output_stays_on_its_scale(features) -> None:
    breakdown = score_card(features, CONTEXT)
    for value in (
        breakdown.staple,
        breakdown.buildaround_signal,
        breakdown.evidence,
        breakdown.staple_feature_coverage,
        breakdown.buildaround_feature_coverage,
    ):
        assert 0.0 <= value <= 100.0
    assert abs(breakdown.distinctiveness_delta) <= 100.0
    expected = breakdown.buildaround_signal - breakdown.staple
    assert abs(breakdown.distinctiveness_delta - expected) <= HALF_STEP


@given(card_features(), st.sampled_from(EVIDENCE_COUNTS), st.integers(1, 5_000))
def test_more_evidence_never_lowers_the_evidence_score(features, measure, extra) -> None:
    raised = replace(features, **{measure: getattr(features, measure) + extra})
    assert score_card(raised, CONTEXT).evidence >= score_card(features, CONTEXT).evidence


@given(card_features())
def test_staple_is_an_average_of_the_known_features_only(features) -> None:
    """Unknown never counts as zero: the score lies within the known values' range."""

    known = [getattr(features, name).value for name in STAPLE_FEATURES]
    known = [value for value in known if value is not None]
    breakdown = score_card(features, CONTEXT)
    if not known:
        assert (breakdown.staple, breakdown.staple_feature_coverage) == (0.0, 0.0)
        return
    assert 100 * min(known) - HALF_STEP <= breakdown.staple <= 100 * max(known) + HALF_STEP


@given(card_features(), st.sampled_from(OBSERVATION_FIELDS), known_observations())
def test_observing_an_unknown_feature_never_lowers_coverage(features, name, observed) -> None:
    assume(not getattr(features, name).is_known)
    before = score_card(features, CONTEXT)
    after = score_card(replace(features, **{name: observed}), CONTEXT)
    assert after.staple_feature_coverage >= before.staple_feature_coverage
    assert after.buildaround_feature_coverage >= before.buildaround_feature_coverage


# --- Max ratio -------------------------------------------------------------------------


@given(scoring_inputs(min_size=1), st.sampled_from(("deck_count", "event_count")))
def test_max_ratio_scores_the_leader_100_and_nobody_above(cards, measure) -> None:
    run = MaxRatioMethod(MaxRatioConfig(measure=measure)).score(cards, CONTEXT)
    counts = {card.card_id: getattr(card.features, measure) for card in cards}
    scores = {card_id: values["max_ratio"] for card_id, values in by_card(run).items()}
    if max(counts.values()) == 0:
        assert set(scores.values()) == {None}
        return
    leader = max(counts.values())
    for card_id, score in scores.items():
        assert score is not None
        assert 0.0 <= score <= 100.0
        assert (score == 100.0) >= (counts[card_id] == leader)
    ordered = sorted(counts, key=counts.__getitem__)
    assert [scores[card_id] for card_id in ordered] == sorted(scores.values())


# --- Percentile methods ----------------------------------------------------------------


@given(st.dictionaries(st.text(max_size=3), st.integers(-3, 3) | unit, max_size=20))
def test_percentiles_are_mid_ranks_that_keep_the_order(values) -> None:
    ranks = percentiles(values)
    assert ranks.keys() == values.keys()
    for card_id, rank in ranks.items():
        assert 0.0 < rank < 1.0
        for other, other_rank in ranks.items():
            if values[card_id] < values[other]:
                assert rank < other_rank
            elif values[card_id] == values[other]:
                assert rank == other_rank
    if ranks:
        assert sum(ranks.values()) == pytest.approx(len(ranks) / 2)


@pytest.mark.parametrize("method", PERCENTILE_METHODS, ids=lambda m: m.method_id)
@given(cards=scoring_inputs(), data=st.data())
def test_percentile_scores_do_not_depend_on_input_order(method, cards, data) -> None:
    shuffled = data.draw(st.permutations(cards))
    assert by_card(method.score(shuffled, CONTEXT)) == by_card(method.score(cards, CONTEXT))


@pytest.mark.parametrize("method", PERCENTILE_METHODS, ids=lambda m: m.method_id)
@given(cards=scoring_inputs())
def test_percentile_scores_are_unknown_or_on_the_scale(method, cards) -> None:
    for values in by_card(method.score(cards, CONTEXT)).values():
        assert values["score"] is None or 0.0 <= values["score"] <= 100.0


@given(scoring_inputs())
def test_constructed_score_is_unknown_exactly_when_no_component_is(cards) -> None:
    scores = by_card(ConstructedMethod().score(cards, CONTEXT))
    for card in cards:
        f = card.features
        measurable = (
            (f.win_rate.is_known and f.field_win_rate is not None)
            or (f.top_cut_rate.is_known and bool(f.field_top_cut_rate))
            or f.incidence.is_known
        )
        assert (scores[card.card_id]["score"] is not None) == measurable


@given(scoring_inputs())
def test_signature_score_is_unknown_exactly_without_a_home_archetype(cards) -> None:
    scores = by_card(SignatureMethod().score(cards, CONTEXT))
    for card in cards:
        known = card.features.archetype_adoption.is_known
        assert (scores[card.card_id]["score"] is not None) == known


@given(scoring_inputs(min_size=1), st.data())
def test_a_better_win_rate_never_lowers_the_constructed_score(cards, data) -> None:
    index = data.draw(st.integers(0, len(cards) - 1))
    games = data.draw(st.integers(1, 500))
    worse, better = sorted(data.draw(st.tuples(unit, unit)))
    field = data.draw(unit)

    def with_win_rate(value: float) -> list[ScoringInput]:
        observed = FeatureObservation.known(value, support=games)
        return [
            ScoringInput(c.card_id, replace(c.features, win_rate=observed, field_win_rate=field))
            if position == index
            else c
            for position, c in enumerate(cards)
        ]

    target = cards[index]
    cards, changed = with_win_rate(worse), with_win_rate(better)
    before = by_card(ConstructedMethod().score(cards, CONTEXT))[target.card_id]["score"]
    after = by_card(ConstructedMethod().score(changed, CONTEXT))[target.card_id]["score"]
    assert before is not None
    assert after is not None
    assert after >= before


# --- Overall grade ---------------------------------------------------------------------

format_grades = st.lists(
    st.builds(
        FormatGrades,
        format_name=st.sampled_from(("Modern", "Legacy", "Pauper", "Vintage", "Pioneer")),
        decks=st.integers(0, 100_000),
        scores=st.dictionaries(
            st.sampled_from("abcdefgh"), st.floats(0.0, 100.0, allow_nan=False), max_size=8
        ),
    ),
    max_size=5,
    unique_by=lambda grades: grades.format_name,
)


@given(st.integers(0, 10**9), st.integers(0, 10**9))
def test_a_format_counts_more_with_more_decks_but_never_fully(low, high) -> None:
    method = OverallMethod()
    low, high = sorted((low, high))
    assert 0.0 <= method.weight(low) <= method.weight(high) < 1.0


@given(format_grades)
def test_an_overall_blend_stays_between_the_prior_and_the_card_scores(formats) -> None:
    method = OverallMethod()
    graded = {s.card_id: s for s in method.score(formats)}
    counted = [f for f in formats if method.weight(f.decks)]
    assert graded.keys() == {card for f in counted for card in f.scores}
    for card_id, score in graded.items():
        values = [f.scores[card_id] for f in counted if card_id in f.scores]
        values.append(method.config.prior_score)
        blend = score.inputs["blend"]
        assert blend is not None
        assert min(values) - 1e-4 <= blend <= max(values) + 1e-4
        assert 0.0 < (score.values["score"] or 0.0) < 100.0


@given(format_grades, st.data())
def test_the_overall_grade_does_not_depend_on_format_order(formats, data) -> None:
    shuffled = data.draw(st.permutations(formats))
    method = OverallMethod()
    assert {s.card_id: dict(s.values) for s in method.score(shuffled)} == {
        s.card_id: dict(s.values) for s in method.score(formats)
    }

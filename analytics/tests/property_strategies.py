"""Hypothesis strategies for the analytical types (SYNTHETIC data for property tests)."""

from __future__ import annotations

from dataclasses import fields
from datetime import UTC, date, datetime

from hypothesis import strategies as st

from mtg_scorer.domain import (
    CoverageDimension,
    CoverageProfile,
    CoverageScope,
    DeckCard,
    DeckEntry,
    Provenance,
    Standing,
    Tournament,
)
from mtg_scorer.features import CardFeatures, FeatureObservation
from mtg_scorer.scoring import ScoreContext, ScoringInput

CONTEXT = ScoreContext("synthetic-snapshot", "synthetic-pipeline")
RETRIEVED = datetime(2026, 9, 1, tzinfo=UTC)

unit = st.floats(min_value=0.0, max_value=1.0, allow_nan=False)
counts = st.integers(min_value=0, max_value=5_000)
OBSERVATION_FIELDS = tuple(
    f.name for f in fields(CardFeatures) if f.type in ("FeatureObservation", FeatureObservation)
)


@st.composite
def known_observations(draw: st.DrawFn) -> FeatureObservation:
    opportunity = draw(st.none() | st.integers(min_value=0, max_value=5_000))
    support = draw(
        st.integers(min_value=0, max_value=5_000 if opportunity is None else opportunity)
    )
    return FeatureObservation.known(draw(unit), support=support, opportunity_count=opportunity)


observations = st.just(FeatureObservation.unknown()) | known_observations()


@st.composite
def card_features(draw: st.DrawFn) -> CardFeatures:
    values = {name: draw(observations) for name in OBSERVATION_FIELDS}
    return CardFeatures(
        **values,
        field_win_rate=draw(st.none() | unit),
        field_top_cut_rate=draw(st.none() | unit),
        field_archetype_concentration=draw(st.none() | unit),
        deck_count=draw(counts),
        event_count=draw(counts),
        full_field_match_count=draw(counts),
    )


card_ids = st.text(alphabet="abcdefghij", min_size=1, max_size=4)


def scoring_inputs(min_size: int = 0, max_size: int = 8) -> st.SearchStrategy[list[ScoringInput]]:
    """Cards with distinct ids, as one stratum's population."""

    return st.lists(
        st.tuples(card_ids, card_features()),
        min_size=min_size,
        max_size=max_size,
        unique_by=lambda pair: pair[0],
    ).map(lambda pairs: [ScoringInput(card_id, features) for card_id, features in pairs])


def provenance(record_id: str) -> Provenance:
    return Provenance("synthetic", record_id, RETRIEVED, "synthetic-v1", "synthetic.json")


FORMATS = ("Modern", "Legacy")
event_ids = st.text(alphabet="0123456789", min_size=1, max_size=3).map(lambda s: f"e{s}")
event_dates = st.dates(min_value=date(2026, 1, 1), max_value=date(2026, 12, 31))


@st.composite
def coverage(draw: st.DrawFn) -> CoverageProfile:
    expected = draw(st.none() | st.integers(min_value=0, max_value=64))
    observed = draw(st.none() | st.integers(min_value=0, max_value=expected or 64))
    if expected is not None and observed is not None and observed > expected:
        observed = expected
    scope = CoverageScope.NONE if observed == 0 else CoverageScope.PARTIAL
    return CoverageProfile(decklists=CoverageDimension(scope, observed, expected))


@st.composite
def tournaments(draw: st.DrawFn, event_id: str) -> Tournament:
    return Tournament(
        provenance=provenance(event_id),
        occurred_on=draw(event_dates),
        format_name=draw(st.sampled_from(FORMATS)),
        coverage=draw(coverage()),
    )


def deck(deck_id: str, event_id: str) -> DeckEntry:
    return DeckEntry(
        provenance(deck_id),
        event_id,
        (DeckCard("00000000-0000-0000-0000-000000000001", "Lightning Bolt", 4),),
    )


def standing(deck_id: str, event_id: str) -> Standing:
    return Standing(provenance(deck_id), event_id, deck_id, wins=1, losses=1, draws=0)

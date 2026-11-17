"""Properties of cohort selection and the TopDeck top-cut reading (SYNTHETIC data)."""

from datetime import date

from hypothesis import given
from hypothesis import strategies as st
from property_strategies import FORMATS, deck, event_ids, standing, tournaments

from mtg_scorer.ingest.topdeck import (
    BRACKET_RECORD,
    INCONSISTENT_ORDER,
    NO_TOP_CUT,
    STANDING_ORDER,
    UNKNOWN_TOP_CUT,
    _top_cut,
)
from mtg_scorer.tournament_features import CohortRules, ExcludedEvent, select_cohort


@st.composite
def cohort_inputs(draw: st.DrawFn):
    ids = draw(st.lists(event_ids, max_size=10, unique=True))
    events = [draw(tournaments(event_id)) for event_id in ids]
    # Decks and standings may name events the source never listed.
    known = st.sampled_from(ids) if ids else st.nothing()
    deck_events = draw(st.lists(known | event_ids, max_size=20))
    decks = [deck(f"d{n}", event_id) for n, event_id in enumerate(deck_events)]
    standings = [standing(d.source_deck_id, d.source_event_id) for d in decks]
    deck_ids = [d.source_deck_id for d in decks] or ["x"]
    incomplete = draw(st.sets(st.sampled_from(deck_ids)))
    starts_on = draw(st.dates(min_value=date(2026, 1, 1), max_value=date(2026, 11, 30)))
    ends_before = draw(st.dates(min_value=starts_on, max_value=date(2026, 12, 31)))
    if ends_before == starts_on:
        ends_before = date(2027, 1, 1)
    excluded = draw(st.lists(st.sampled_from(ids), unique=True) if ids else st.just([]))
    rules = CohortRules(
        version="synthetic-v1",
        format_name=draw(st.sampled_from(FORMATS)),
        starts_on=starts_on.isoformat(),
        ends_before=ends_before.isoformat(),
        min_decklist_coverage=draw(st.floats(min_value=0.01, max_value=1.0)),
        excluded_events=tuple(ExcludedEvent(event_id, "synthetic") for event_id in excluded),
    )
    return events, decks, standings, incomplete, rules


def eligible(event, rules: CohortRules) -> bool:
    coverage = event.coverage.decklists.observed_fraction
    return (
        event.source_event_id not in {e.source_event_id for e in rules.excluded_events}
        and event.format_name == rules.format_name
        and date.fromisoformat(rules.starts_on)
        <= event.occurred_on
        < date.fromisoformat(rules.ends_before)
        and coverage is not None
        and coverage >= rules.min_decklist_coverage
    )


@given(cohort_inputs())
def test_an_event_is_included_exactly_when_it_meets_every_rule(inputs) -> None:
    events, decks, standings, incomplete, rules = inputs
    cohort = select_cohort(events, decks, standings, rules, incomplete_decks=incomplete)
    included = [e.source_event_id for e in cohort.tournaments]
    excluded = [e.source_event_id for e in cohort.excluded_events]
    assert sorted(included + excluded) == sorted(e.source_event_id for e in events)
    assert set(included) == {e.source_event_id for e in events if eligible(e, rules)}
    assert included == sorted(included)


@given(cohort_inputs())
def test_only_complete_decks_and_standings_of_included_events_remain(inputs) -> None:
    events, decks, standings, incomplete, rules = inputs
    cohort = select_cohort(events, decks, standings, rules, incomplete_decks=incomplete)
    included = {e.source_event_id for e in cohort.tournaments}
    in_events = [d for d in decks if d.source_event_id in included]
    assert list(cohort.decks) == [d for d in in_events if d.source_deck_id not in incomplete]
    assert cohort.incomplete_deck_count == len(in_events) - len(cohort.decks)
    assert list(cohort.standings) == [s for s in standings if s.source_event_id in included]


@given(cohort_inputs(), st.data())
def test_the_cohort_does_not_depend_on_event_order(inputs, data) -> None:
    events, decks, standings, incomplete, rules = inputs
    shuffled = data.draw(st.permutations(events))
    assert select_cohort(shuffled, decks, standings, rules, incomplete_decks=incomplete) == (
        select_cohort(events, decks, standings, rules, incomplete_decks=incomplete)
    )


# --- TopDeck top cut -------------------------------------------------------------------

# Readable counts, and values the source occasionally sends instead.
record_values = st.integers(0, 12) | st.sampled_from([None, -1, "8", True])
rows = st.lists(
    st.fixed_dictionaries(
        {},
        optional={
            "wins": record_values,
            "winsBracket": record_values,
            "lossesBracket": record_values,
        },
    ),
    max_size=12,
)


def readable(value: object) -> bool:
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


@given(rows, st.none() | st.integers(0, 16))
def test_top_cut_reads_one_verdict_per_player(players, size) -> None:
    made, method = _top_cut(players, size)
    assert len(made) == len(players)
    if size is None or size == 0 or method == INCONSISTENT_ORDER:
        assert set(made) <= {None}
        assert method == (
            UNKNOWN_TOP_CUT if size is None else NO_TOP_CUT if size == 0 else INCONSISTENT_ORDER
        )
        return
    bracket = [(row.get("winsBracket"), row.get("lossesBracket")) for row in players]
    if players and all(readable(won) and readable(lost) for won, lost in bracket):
        assert method == BRACKET_RECORD
        assert made == [won + lost > 0 for won, lost in bracket]
        return
    assert method == STANDING_ORDER
    assert made == [position < size for position in range(len(players))]
    wins = [row["wins"] for row in players]
    inside = [w for w, cut in zip(wins, made, strict=True) if cut]
    outside = [w for w, cut in zip(wins, made, strict=True) if not cut]
    # Read from the response order only when nobody below the cut won more.
    assert not inside or not outside or min(inside) >= max(outside)


@given(rows, st.integers(1, 16))
def test_top_cut_never_reads_standings_with_an_unreadable_win_count(players, size) -> None:
    made, method = _top_cut(players, size)
    if any(not readable(row.get("wins")) for row in players) and method != BRACKET_RECORD:
        assert method == INCONSISTENT_ORDER
        assert set(made) <= {None}

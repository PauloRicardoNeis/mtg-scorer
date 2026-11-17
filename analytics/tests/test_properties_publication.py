"""Properties of name keys, canonical JSON and score-run files (SYNTHETIC data)."""

import json
import string
import tempfile
import unicodedata
from pathlib import Path

import pytest
from hypothesis import assume, given
from hypothesis import strategies as st

from mtg_scorer.normalize.names import name_key
from mtg_scorer.publish.artifact import canonical_bytes
from mtg_scorer.publish.score_run import results_sha256, write_score_run

ASCII_WHITESPACE = " \t\r\n\f\v"
# Name-like text: letters, combining marks, compatibility forms and every kind of space,
# so normalization, case folding and whitespace interact.
names = st.text(
    st.sampled_from(string.ascii_letters + ASCII_WHITESPACE + "/-'")
    | st.characters(categories=["Lu", "Ll", "Mn", "Zs", "Nd", "Po"])
    | st.sampled_from(["̌", "̊", "́", "̂", "\u0085", " ", "Ａ"]),
    max_size=24,
)
NAME_KEY_FIXTURE = Path(__file__).parents[2] / "contracts/fixtures/name-key-v1.json"


# --- Name key --------------------------------------------------------------------------


def test_lowercasing_cannot_leave_a_key_that_normalizes_again() -> None:
    # "J" + combining caron has no precomposed capital; its lowercase composes to U+01F0.
    assert name_key("J̌") == "ǰ"
    assert name_key(name_key("J̌")) == name_key("J̌")


@given(names)
def test_a_name_key_is_its_own_key(name) -> None:
    key = name_key(name)
    assert name_key(key) == key


@given(names)
def test_a_name_key_is_normalized_lowercase_and_single_spaced(name) -> None:
    key = name_key(name)
    assert unicodedata.is_normalized("NFKC", key)
    assert not any(c in string.ascii_uppercase for c in key)
    assert key == key.strip(ASCII_WHITESPACE)
    assert not any(c in ASCII_WHITESPACE.replace(" ", "") for c in key)
    assert "  " not in key


@given(names)
def test_ascii_case_never_changes_a_name_key(name) -> None:
    # A capital followed by a mark may compose to a non-ASCII capital ("A" + caron is
    # U+01CD), which v1 keeps as it is, like "Æ"; so only unmarked text is case-blind.
    assume(not any(unicodedata.category(c) == "Mn" for c in unicodedata.normalize("NFD", name)))
    swapped = name.translate(str.maketrans(string.ascii_letters, string.ascii_letters.swapcase()))
    assert name_key(swapped) == name_key(name)


@given(st.lists(names, min_size=1, max_size=4), st.data())
def test_how_ascii_whitespace_is_spelled_never_changes_a_name_key(words, data) -> None:
    gaps = st.text(st.sampled_from(ASCII_WHITESPACE), min_size=1, max_size=3)
    first = data.draw(gaps).join(words)
    second = data.draw(gaps).join(words)
    assert name_key(first) == name_key(second)


@pytest.mark.parametrize(
    "case",
    json.loads(NAME_KEY_FIXTURE.read_text(encoding="utf-8"))["cases"],
    ids=lambda case: case["why"],
)
def test_name_keys_match_the_vectors_shared_with_java(case) -> None:
    assert name_key(case["input"]) == case["key"]
    assert name_key(case["key"]) == case["key"]


# --- Canonical JSON --------------------------------------------------------------------

json_values = st.recursive(
    st.none()
    | st.booleans()
    | st.integers(-(2**53), 2**53)
    | st.floats(allow_nan=False, allow_infinity=False)
    | st.text(max_size=8),
    lambda children: (
        st.lists(children, max_size=4) | st.dictionaries(st.text(max_size=6), children, max_size=4)
    ),
    max_leaves=20,
)


def reordered(value, rotate: int):
    """The same JSON value with every object's keys inserted in another order."""

    if isinstance(value, dict):
        items = list(value.items())
        shift = rotate % len(items) if items else 0
        return {k: reordered(v, rotate + 1) for k, v in items[shift:] + items[:shift]}
    if isinstance(value, list):
        return [reordered(item, rotate) for item in value]
    return value


@given(json_values, st.integers(0, 7))
def test_canonical_bytes_ignore_key_order(value, rotate) -> None:
    assert canonical_bytes(reordered(value, rotate)) == canonical_bytes(value)


@given(json_values)
def test_canonical_bytes_round_trip_and_are_stable(value) -> None:
    raw = canonical_bytes(value)
    assert json.loads(raw) == value
    assert canonical_bytes(json.loads(raw)) == raw


# --- Score-run files -------------------------------------------------------------------

run_ids = st.text("0123456789abcdef", min_size=64, max_size=64).map(lambda h: f"scores-{h}")
raw_files = st.lists(
    st.fixed_dictionaries({"name": st.text(max_size=8), "retrieved_at": st.text(max_size=8)}),
    max_size=3,
)
bodies = st.dictionaries(
    st.text(min_size=1, max_size=6).filter(lambda k: k not in ("score_run_id", "raw_files")),
    json_values,
    min_size=1,
    max_size=4,
)


def accept(_document) -> None:
    """The schema is tested elsewhere; these properties are about identity and files."""


@given(run_ids, bodies, raw_files, raw_files)
def test_results_hash_ignores_raw_file_metadata_and_nothing_else(
    run_id, body, files, other_files
) -> None:
    document = {"score_run_id": run_id, **body, "raw_files": files}
    assert results_sha256({**document, "raw_files": other_files}) == results_sha256(document)
    for key in body:
        changed = {**document, key: [body[key]]}
        assert results_sha256(changed) != results_sha256(document)


@given(run_ids, bodies, raw_files, raw_files)
def test_rewriting_a_run_returns_the_same_file_unchanged(run_id, body, files, other_files) -> None:
    document = {"score_run_id": run_id, **body, "raw_files": files}
    with tempfile.TemporaryDirectory() as root:
        path = write_score_run(document, Path(root), accept)
        written = path.read_bytes()
        assert json.loads(written) == document
        again = write_score_run({**document, "raw_files": other_files}, Path(root), accept)
        assert again == path
        assert path.read_bytes() == written
        assert [p.name for p in Path(root).iterdir()] == [path.name]


@given(run_ids, bodies, st.data())
def test_a_run_with_different_results_never_overwrites_its_file(run_id, body, data) -> None:
    document = {"score_run_id": run_id, **body, "raw_files": []}
    key = data.draw(st.sampled_from(sorted(body)))
    replacement = data.draw(json_values)
    assume(canonical_bytes(replacement) != canonical_bytes(body[key]))
    with tempfile.TemporaryDirectory() as root:
        path = write_score_run(document, Path(root), accept)
        written = path.read_bytes()
        with pytest.raises(ValueError, match="different results"):
            write_score_run({**document, key: replacement}, Path(root), accept)
        assert path.read_bytes() == written

"""Name-key v1 conformance shared with Java query normalization."""

import re
import unicodedata

_ASCII_LOWER = str.maketrans("ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz")


def name_key(value: str) -> str:
    """NFKC, ASCII lowercase, trim/collapse ASCII whitespace; preserve accents.

    Lowercasing can make a letter composable with the mark after it ("J" plus a caron
    has no precomposed capital, "j" plus a caron is U+01F0), so the lowercase text is
    normalized again: every key is then its own key, as cursor and alias validation
    require.
    """

    value = unicodedata.normalize(
        "NFKC", unicodedata.normalize("NFKC", value).translate(_ASCII_LOWER)
    )
    return re.sub(r"[ \t\r\n\f\v]+", " ", value).strip(" \t\r\n\f\v")

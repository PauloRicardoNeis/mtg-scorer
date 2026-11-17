import fc from "fast-check";
import { describe, expect, it } from "vitest";
import {
  cardDecksHref,
  DECK_OFFSET,
  DECK_RUN,
  deckPageHref,
  deckParams,
  FROM_CARD,
  printingParams,
  queryParams,
  rankedCardHref,
  type SearchParams,
} from "./urls";

// Values as Next.js hands them over: whole graphemes, never lone surrogates.
const text = fc.string({ unit: "grapheme", maxLength: 12 });
// Ids the API returns (UUIDs, "scores-<hash>"), plus any text that is not a dot segment,
// which a browser would resolve away.
const id = fc
  .oneof(
    fc.uuid(),
    fc.string({ unit: "grapheme", minLength: 1, maxLength: 16 }),
  )
  .filter((value) => value !== "." && value !== "..");
const PRINTING_KEYS = ["catalog_snapshot_id", "set", "rarity", "game", "limit"];
const keys = fc.oneof(
  fc.constantFrom(...PRINTING_KEYS, "q", "cursor", DECK_RUN, DECK_OFFSET),
  text,
);
const searchParams: fc.Arbitrary<SearchParams> = fc.dictionary(
  keys,
  fc.oneof(text, fc.array(text, { maxLength: 3 }), fc.constant(undefined)),
  { maxKeys: 6 },
);
const query = fc
  .array(fc.tuple(keys, text), { maxLength: 8 })
  .map((pairs) => new URLSearchParams(pairs));

/** What a link resolves to once a browser has parsed it. */
const open = (href: string) => new URL(href, "https://mtg.example");

describe("queryParams", () => {
  it("keeps every value of every key, in order, through the URL text", () => {
    fc.assert(
      fc.property(searchParams, (values) => {
        const parsed = new URLSearchParams(queryParams(values).toString());
        for (const [key, value] of Object.entries(values)) {
          const expected = Array.isArray(value)
            ? value
            : value === undefined
              ? []
              : [value];
          expect(parsed.getAll(key)).toEqual(expected);
        }
        expect(new Set(parsed.keys())).toEqual(
          new Set(
            Object.entries(values)
              .filter(([, value]) =>
                Array.isArray(value) ? value.length : value !== undefined,
              )
              .map(([key]) => key),
          ),
        );
      }),
    );
  });
});

describe("printingParams", () => {
  it("keeps exactly the printing filters and is idempotent", () => {
    fc.assert(
      fc.property(query, (input) => {
        const result = printingParams(input);
        for (const key of new Set(result.keys()))
          expect(PRINTING_KEYS).toContain(key);
        for (const key of PRINTING_KEYS)
          expect(result.getAll(key)).toEqual(input.getAll(key));
        expect(printingParams(result).toString()).toBe(result.toString());
      }),
    );
  });
});

describe("deckParams", () => {
  it("passes the run when set and the offset only when it is a short number", () => {
    fc.assert(
      fc.property(
        query,
        fc.option(fc.oneof(text, fc.nat().map(String))),
        (input, offset) => {
          if (offset !== null) input.set(DECK_OFFSET, offset);
          const result = deckParams(input);
          const run = input.get(DECK_RUN);
          expect(result.get("score_run_id")).toBe(run ? run : null);
          const given = input.get(DECK_OFFSET);
          expect(result.get("offset")).toBe(
            given && /^[0-9]{1,7}$/.test(given) ? given : null,
          );
        },
      ),
    );
  });
});

describe("deck and card links", () => {
  it("a deck page link keeps the card, its catalog and the deck list's page", () => {
    fc.assert(
      fc.property(id, fc.nat(), id, query, (run, position, card, input) => {
        const url = open(deckPageHref(run, position, card, input));
        expect(url.pathname.split("/").map(decodeURIComponent)).toEqual([
          "",
          "decks",
          run,
          String(position),
        ]);
        expect(url.searchParams.get(FROM_CARD)).toBe(card);
        for (const key of ["catalog_snapshot_id", DECK_OFFSET])
          expect(url.searchParams.get(key)).toBe(input.get(key) || null);
      }),
    );
  });

  it("the way back from a deck page lands on the card's deck list at the same page", () => {
    fc.assert(
      fc.property(id, id, query, (card, run, input) => {
        const url = open(cardDecksHref(card, run, input));
        expect(url.pathname.split("/").map(decodeURIComponent)).toEqual([
          "",
          "cards",
          card,
        ]);
        expect(url.hash).toBe("#decks");
        expect(url.searchParams.get(DECK_RUN)).toBe(run);
        for (const key of ["catalog_snapshot_id", DECK_OFFSET])
          expect(url.searchParams.get(key)).toBe(input.get(key) || null);
      }),
    );
  });

  it("a ranked card has a link exactly when it has a printing in a joined catalog", () => {
    fc.assert(
      fc.property(
        id,
        fc.option(fc.constant({}), { nil: null }),
        fc.option(id, { nil: null }),
        (card, preview, snapshot) => {
          const href = rankedCardHref(
            { oracle_id: card, preview_printing: preview as never },
            snapshot,
          );
          expect(href === null).toBe(!preview || !snapshot);
        },
      ),
    );
  });

  it("a ranked card links to its page in the joined catalog", () => {
    fc.assert(
      fc.property(id, id, (card, snapshot) => {
        const href = rankedCardHref(
          { oracle_id: card, preview_printing: {} as never },
          snapshot,
        );
        const url = open(href!);
        expect(url.pathname.split("/").map(decodeURIComponent)).toEqual([
          "",
          "cards",
          card,
        ]);
        expect(url.searchParams.get("catalog_snapshot_id")).toBe(snapshot);
      }),
    );
  });
});

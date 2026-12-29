import fc from "fast-check";
import { describe, expect, it } from "vitest";
import * as format from "@/lib/format";
import { locales } from "./locales";
import { messages } from "./messages";
import { createI18n } from "./translator";

// Placeholder names include ones every object inherits, which only a value supplied for
// that message may fill.
const INHERITED = [
  "constructor",
  "toString",
  "valueOf",
  "hasOwnProperty",
  "__proto__",
];
const name = fc.oneof(
  fc.stringMatching(/^\w{1,8}$/),
  fc.constantFrom(...INHERITED),
);
// Literal text between placeholders: anything without braces, so it cannot form one.
const literal = fc
  .string({ unit: "grapheme", maxLength: 8 })
  .filter((s) => !/[{}]/.test(s));
const template = fc
  .array(fc.tuple(literal, name), { maxLength: 5 })
  .chain((holes) =>
    literal.map((tail) => ({
      holes,
      tail,
      text: holes.map(([l, n]) => `${l}{${n}}`).join("") + tail,
    })),
  );
const code = fc.constantFrom(...locales.map(({ code }) => code));

describe("fill", () => {
  it("renders every supplied placeholder once and leaves the rest as written", () => {
    fc.assert(
      fc.property(
        code,
        template,
        // Values may themselves look like placeholders; they are never filled again.
        fc.dictionary(
          name,
          fc.oneof(
            fc.string({ maxLength: 6 }),
            fc.constant("{x}"),
            fc.integer(),
          ),
        ),
        (locale, { holes, tail, text }, values) => {
          const i18n = createI18n(locale, messages[locale]);
          const expected =
            holes
              .map(([piece, hole]) => {
                if (!Object.hasOwn(values, hole)) return `${piece}{${hole}}`;
                const value = values[hole];
                return (
                  piece +
                  (typeof value === "number"
                    ? format.count(value, locale)
                    : value)
                );
              })
              .join("") + tail;
          expect(i18n.fill(text, values)).toBe(expected);
        },
      ),
    );
  });
});

describe("plural", () => {
  it("picks the locale's form for the count and fills the count the locale's way", () => {
    const forms = {
      one: "{count} deck",
      few: "{count} decki",
      other: "{count} decks",
    };
    fc.assert(
      fc.property(code, fc.nat(), (locale, n) => {
        const i18n = createI18n(locale, messages[locale]);
        const category = new Intl.PluralRules(locale).select(n);
        const form = forms[category as keyof typeof forms] ?? forms.other;
        expect(i18n.plural(forms, n)).toBe(
          form.replace("{count}", format.count(n, locale)),
        );
      }),
    );
  });
});

describe("rich", () => {
  it("keeps every literal piece and puts one part in each placeholder", () => {
    fc.assert(
      fc.property(template, ({ holes, tail, text }) => {
        const i18n = createI18n("en", messages.en);
        const pieces = i18n.rich(text, {}) as unknown[];
        expect(pieces).toHaveLength(holes.length * 2 + 1);
        expect(pieces.filter((_, index) => index % 2 === 0)).toEqual([
          ...holes.map(([piece]) => piece),
          tail,
        ]);
      }),
    );
  });
});

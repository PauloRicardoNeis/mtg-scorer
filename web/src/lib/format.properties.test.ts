import fc from "fast-check";
import { describe, expect, it } from "vitest";
import { locales } from "@/i18n/locales";
import {
  count,
  daysBetween,
  decimal,
  deltaTone,
  grade,
  gradeTone,
  liftTone,
  percent,
  share,
  signed,
  type Tone,
} from "./format";

// Properties over generated numbers in every supported locale; the budget is set in
// src/test/setup.ts.
const locale = fc.constantFrom(...locales.map(({ code }) => code));
const finite = fc.double({
  noNaN: true,
  noDefaultInfinity: true,
  min: -1e9,
  max: 1e9,
});
const anyNumber = fc.double();
const digits = fc.constantFrom(0, 1, 2);
const GRADES = ["F", "D", "C−", "C", "C+", "B−", "B", "B+", "A−", "A", "A+"];
const TONES: Tone[] = ["negative", "neutral", "positive"];

/** A number formatted the locale's way, read back: "1.234,5" in German is 1234.5. */
function parse(text: string, code: string): number {
  const parts = new Intl.NumberFormat(code).formatToParts(1.5);
  const separator = parts.find((part) => part.type === "decimal")!.value;
  return Number(text.replace("−", "-").replace(separator, "."));
}

describe("decimal", () => {
  it("reads back as the value rounded to its digits, in every locale", () => {
    fc.assert(
      fc.property(finite, digits, locale, (value, places, code) => {
        const text = decimal(value, places, code);
        const step = 10 ** -places;
        expect(Math.abs(parse(text, code) - value)).toBeLessThanOrEqual(
          step / 2 + Math.abs(value) * 1e-12,
        );
        const decimals = text.split(/[^0-9]/).at(-1)!;
        expect(places === 0 ? text : decimals).toMatch(
          places === 0 ? /^−?[0-9]+$/ : new RegExp(`^[0-9]{${places}}$`),
        );
      }),
    );
  });

  it("never shows a minus sign on zero", () => {
    fc.assert(
      fc.property(finite, digits, locale, (value, places, code) => {
        const text = decimal(value, places, code);
        expect(parse(text, code) === 0 && text.includes("−")).toBe(false);
      }),
    );
  });
});

describe("signed", () => {
  it("carries a sign exactly when the delta's tone is not neutral", () => {
    fc.assert(
      fc.property(anyNumber, locale, (value, code) => {
        const text = signed(value, code);
        const tone = deltaTone(value);
        expect(text.startsWith("+")).toBe(tone === "positive");
        expect(text.includes("−")).toBe(tone === "negative");
      }),
    );
  });
});

describe("tones and grades", () => {
  it("order with the value they describe", () => {
    fc.assert(
      fc.property(finite, finite, (first, second) => {
        const [low, high] = first <= second ? [first, second] : [second, first];
        expect(GRADES.indexOf(grade(low))).toBeLessThanOrEqual(
          GRADES.indexOf(grade(high)),
        );
        expect(TONES.indexOf(deltaTone(low))).toBeLessThanOrEqual(
          TONES.indexOf(deltaTone(high)),
        );
        expect(TONES.indexOf(liftTone(low))).toBeLessThanOrEqual(
          TONES.indexOf(liftTone(high)),
        );
      }),
    );
  });

  it("give every number, even NaN and infinities, a grade and its tone", () => {
    fc.assert(
      fc.property(anyNumber, (score) => {
        const letter = grade(score);
        expect(GRADES).toContain(letter);
        expect(["a", "b", "c", "d", "f"]).toContain(gradeTone(letter));
        expect(gradeTone(letter)).toBe(letter[0].toLowerCase());
      }),
    );
  });
});

describe("count, percent and share", () => {
  it("count reads back as the integer it formats", () => {
    fc.assert(
      fc.property(fc.integer(), locale, (value, code) => {
        const parts = new Intl.NumberFormat(code).formatToParts(12345);
        const group = parts.find((part) => part.type === "group")!.value;
        expect(
          Number(count(value, code).replaceAll(group, "").replace("−", "-")),
        ).toBe(value);
      }),
    );
  });

  it("percent wraps the one-decimal value in the locale's percent sign", () => {
    fc.assert(
      fc.property(finite, locale, (points, code) => {
        const text = percent(points, code);
        expect(text).toContain(decimal(points, 1, code));
        expect(text.replace(decimal(points, 1, code), "")).toMatch(/%/);
      }),
    );
  });

  it("share is a dash without a whole and the part's percentage with one", () => {
    fc.assert(
      fc.property(
        fc.nat(),
        fc.integer({ min: -5, max: 100_000 }),
        locale,
        (part, whole, code) => {
          expect(share(part, whole, code)).toBe(
            whole > 0 ? percent((100 * part) / whole, code) : "—",
          );
        },
      ),
    );
  });
});

describe("daysBetween", () => {
  it("counts the days added to a date, across months, years and leap days", () => {
    fc.assert(
      fc.property(
        fc.date({
          min: new Date("1993-01-01"),
          max: new Date("2100-01-01"),
          noInvalidDate: true,
        }),
        fc.integer({ min: -3000, max: 3000 }),
        (start, days) => {
          const from = start.toISOString().slice(0, 10);
          const to = new Date(
            Date.parse(`${from}T00:00:00Z`) + days * 86_400_000,
          )
            .toISOString()
            .slice(0, 10);
          expect(daysBetween(from, to)).toBe(days);
        },
      ),
    );
  });
});

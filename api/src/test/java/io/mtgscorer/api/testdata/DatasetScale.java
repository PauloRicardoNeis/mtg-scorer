package io.mtgscorer.api.testdata;

import java.util.List;
import java.util.Locale;

/**
 * How big a generated dataset is. {@link #PRODUCTION} copies the cardinalities of the published
 * catalog and score runs measured on 2026-11-17 (38,690 cards, 118,324 printings across 1,052 sets,
 * 15 formats plus Overall, about 7 published windows per format, the EDH run at 20,546 cards and
 * 83,339 decks); {@link #SMALL} keeps the same shapes at a size the pull-request lane runs in
 * seconds.
 *
 * @param cards catalog cards, tokens and art cards included
 * @param sets printing sets, promo sets included
 * @param maxPrintings printings of the most reprinted card (basic lands)
 * @param windows published windows per format; only the latest lists its decks
 * @param priceCoverage share of catalog cards with a price
 */
public record DatasetScale(
    String name,
    int cards,
    int sets,
    int maxPrintings,
    int windows,
    double priceCoverage,
    List<FormatProfile> formats) {

  /**
   * One format's runs.
   *
   * @param cards the card pool its decks draw from; about the run's card count
   * @param decks decks in the latest window
   * @param events events those decks come from
   * @param deckSize distinct main deck cards per deck
   * @param playersPerGame 2 for one-on-one formats, 4 for multiplayer
   * @param commander whether decks name commanders, which then name archetypes
   * @param archetypes archetype labels; 0 when the source labels none
   * @param singleton whether a deck plays one copy of each card
   */
  public record FormatProfile(
      String name,
      int cards,
      int decks,
      int events,
      int deckSize,
      int playersPerGame,
      boolean commander,
      int archetypes,
      boolean singleton) {}

  /** The pull-request lane: every shape, a few thousand cards, a few hundred decks per run. */
  public static final DatasetScale SMALL =
      new DatasetScale(
          "small",
          3_000,
          120,
          150,
          3,
          0.87,
          List.of(
              new FormatProfile("Modern", 320, 240, 14, 24, 2, false, 12, false),
              new FormatProfile("Legacy", 360, 200, 12, 23, 2, false, 10, false),
              new FormatProfile("Canadian Highlander", 520, 60, 5, 95, 2, false, 0, true),
              new FormatProfile("EDH", 1_300, 400, 30, 97, 4, true, 60, true),
              new FormatProfile("Duel Commander", 600, 80, 6, 87, 2, true, 20, true)));

  /** The weekly lane: the production cardinalities. */
  public static final DatasetScale PRODUCTION =
      new DatasetScale(
          "production",
          38_690,
          1_052,
          954,
          7,
          0.87,
          List.of(
              new FormatProfile("7pt Highlander", 1_645, 265, 18, 59, 2, false, 0, true),
              new FormatProfile("Canadian Highlander", 2_021, 208, 15, 95, 2, false, 0, true),
              new FormatProfile("Casual EDH", 2_401, 98, 12, 87, 4, true, 44, true),
              new FormatProfile("Duel Commander", 2_392, 106, 10, 87, 2, true, 65, true),
              new FormatProfile("EDH", 20_546, 83_339, 3_258, 97, 4, true, 1_599, true),
              new FormatProfile("Legacy", 1_375, 2_936, 140, 23, 2, false, 168, false),
              new FormatProfile("Modern", 951, 667, 40, 24, 2, false, 91, false),
              new FormatProfile("Old School 93/94", 162, 32, 4, 29, 2, false, 0, false),
              new FormatProfile("Pauper", 1_515, 2_448, 120, 18, 2, false, 128, false),
              new FormatProfile("Pauper EDH", 3_452, 233, 25, 77, 4, true, 114, true),
              new FormatProfile("Premodern", 1_026, 1_598, 80, 19, 2, false, 155, false),
              new FormatProfile("Sealed", 127, 5, 1, 26, 2, false, 0, false),
              new FormatProfile("Standard", 823, 114, 9, 21, 2, false, 49, false),
              new FormatProfile("Tiny Leaders", 659, 28, 4, 46, 2, true, 2, true),
              new FormatProfile("Vintage", 2_769, 429, 30, 41, 2, false, 46, false)));

  /**
   * The scale named by {@code -Dmtg.dataset.scale} or {@code MTG_DATASET_SCALE}; small by default.
   */
  public static DatasetScale configured() {
    String name = System.getProperty("mtg.dataset.scale", System.getenv("MTG_DATASET_SCALE"));
    if (name == null || name.isBlank()) return SMALL;
    return switch (name.toLowerCase(Locale.ROOT)) {
      case "small" -> SMALL;
      case "production" -> PRODUCTION;
      default -> throw new IllegalArgumentException("Unknown dataset scale: " + name);
    };
  }

  public boolean isProduction() {
    return name.equals(PRODUCTION.name());
  }
}

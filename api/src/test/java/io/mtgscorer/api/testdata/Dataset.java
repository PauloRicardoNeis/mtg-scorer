package io.mtgscorer.api.testdata;

import io.mtgscorer.api.testdata.DatasetScale.FormatProfile;
import io.mtgscorer.api.testdata.GeneratedCatalog.Card;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * A whole generated dataset: one catalog, each format's runs for every window plus an Overall run
 * per window, and one price snapshot. Runs are regenerated on demand from the seed, so only the two
 * latest windows, the ones tests compare, are kept in memory.
 */
public final class Dataset {
  public static final long DEFAULT_SEED = 20261117L;

  private final DatasetScale scale;
  private final long seed;
  private final GeneratedCatalog catalog;
  private final Map<Integer, List<GeneratedRun>> kept = new HashMap<>();

  private Dataset(DatasetScale scale, long seed) {
    this.scale = scale;
    this.seed = seed;
    this.catalog = CatalogGenerator.generate(scale, seed);
  }

  public static Dataset generate(DatasetScale scale, long seed) {
    return new Dataset(scale, seed);
  }

  public DatasetScale scale() {
    return scale;
  }

  public long seed() {
    return seed;
  }

  public GeneratedCatalog catalog() {
    return catalog;
  }

  public int windows() {
    return scale.windows();
  }

  public int latestWindow() {
    return scale.windows() - 1;
  }

  /** One window's runs: each format's in profile order, then the Overall run combining them. */
  public synchronized List<GeneratedRun> window(int window) {
    List<GeneratedRun> cached = kept.get(window);
    if (cached != null) return cached;
    List<GeneratedRun> runs = new ArrayList<>();
    for (FormatProfile profile : scale.formats())
      runs.add(ScoreRunGenerator.generate(catalog, profile, window, scale.windows(), seed));
    runs.add(ScoreRunGenerator.overall(List.copyOf(runs), scale.formats(), window, seed));
    List<GeneratedRun> result = List.copyOf(runs);
    if (window >= latestWindow() - 1) kept.put(window, result);
    return result;
  }

  /** A format's run in a window; "Overall" names the combined run. */
  public GeneratedRun run(String format, int window) {
    return window(window).stream()
        .filter(run -> run.formatName().equals(format))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("No generated format " + format));
  }

  /** The price snapshot: a market price for most catalog cards, from one of their printings. */
  public Prices prices() {
    SplittableRandom random = Ids.random(seed, "prices");
    Map<UUID, BigDecimal> usd = new LinkedHashMap<>();
    Map<UUID, UUID> printing = new LinkedHashMap<>();
    for (Card card : catalog.cards()) {
      if (random.nextDouble() >= scale.priceCoverage()) continue;
      // Log-normal around a quarter: most cards are cheap, a few cost thousands.
      double value = Math.exp(Math.log(0.25) + random.nextGaussian() * 1.6);
      usd.put(
          card.oracleId(),
          BigDecimal.valueOf(Math.max(0.01, Math.min(99_999, value)))
              .setScale(2, RoundingMode.HALF_UP));
      printing.put(
          card.oracleId(),
          card.printings().get(random.nextInt(card.printings().size())).scryfallId());
    }
    String id = "prices-" + Ids.sha256("generated-prices/" + seed);
    return new Prices(id, usd, printing);
  }

  public record Prices(String snapshotId, Map<UUID, BigDecimal> usd, Map<UUID, UUID> printing) {
    public static final OffsetDateTime UPDATED_AT =
        OffsetDateTime.of(2026, 9, 27, 9, 0, 0, 0, ZoneOffset.UTC);

    public List<RowSet> rowSets() {
      return List.of(
          new RowSet(
              "prices.price_snapshot",
              null,
              List.of(
                  "price_snapshot_id",
                  "source",
                  "source_snapshot_id",
                  "source_sha256",
                  "source_updated_at",
                  "rule",
                  "card_count"),
              () ->
                  List.<Object[]>of(
                          new Object[] {
                            snapshotId,
                            "scryfall",
                            "scryfall/default-cards/generated",
                            Ids.sha256(snapshotId),
                            UPDATED_AT,
                            "cheapest-paper-usd-v1",
                            usd.size()
                          })
                      .iterator()),
          new RowSet(
              "prices.card_price",
              null,
              List.of("price_snapshot_id", "oracle_id", "usd", "usd_scryfall_id"),
              () ->
                  usd.entrySet().stream()
                      .map(
                          e ->
                              new Object[] {
                                snapshotId, e.getKey(), e.getValue(), printing.get(e.getKey())
                              })
                      .iterator()));
    }
  }
}

package io.mtgscorer.api.testdb;

import static org.assertj.core.api.Assertions.assertThat;

import io.mtgscorer.api.catalog.CatalogQuery;
import io.mtgscorer.api.catalog.CatalogService;
import io.mtgscorer.api.decks.DeckQuery;
import io.mtgscorer.api.decks.DeckService;
import io.mtgscorer.api.rankings.CommanderQuery;
import io.mtgscorer.api.rankings.CommanderService;
import io.mtgscorer.api.rankings.CompareQuery;
import io.mtgscorer.api.rankings.CompareService;
import io.mtgscorer.api.rankings.RankingQuery;
import io.mtgscorer.api.rankings.RankingService;
import io.mtgscorer.api.testdata.Dataset;
import io.mtgscorer.api.testdata.DatasetScale.FormatProfile;
import io.mtgscorer.api.testdata.GeneratedCatalog.Card;
import io.mtgscorer.api.testdata.GeneratedRun;
import io.mtgscorer.api.testdb.StatementRecorder.Recorded;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The plans of the requests the web makes most, at the dataset's size. Each request runs through
 * its service while its statements are recorded; each statement is then explained with ANALYZE. No
 * table that grows with the catalog or the runs may be read by a sequential scan: at the small
 * scale the planner is told to avoid them, so a remaining one is a scan no index can serve; at the
 * production scale the plan is the planner's own choice. The keyset pages must read through their
 * index. A report of every statement's time lands in {@code target/postgres-reports}.
 */
@PostgresTest
class HotQueryPlanTests {
  /** Tables of a fixed handful of rows, or one per run or snapshot: scanning them is free. */
  static final Set<String> SMALL_TABLES =
      Set.of(
          "catalog_snapshot",
          "catalog_publication_attempt",
          "active_catalog",
          "catalog_import_job",
          "score_run",
          "score_run_method",
          "score_publication_attempt",
          "active_score_run",
          "price_snapshot",
          "active_price_snapshot",
          "flyway_schema_history");

  /** A statement slower than this, in milliseconds of execution, is reported as slow. */
  static final double SLOW_MS = 300;

  /** Slower than this fails the test: a plan gone pathological, not a slow machine. */
  static final double FAILING_MS = 5_000;

  @Autowired private StatementRecorder recorder;
  @Autowired private CatalogService catalog;
  @Autowired private RankingService rankings;
  @Autowired private CompareService compare;
  @Autowired private CommanderService commanders;
  @Autowired private DeckService decks;

  private static final GeneratedDatabase DATABASE = GeneratedDatabase.get();
  private static final List<String> REPORT = new ArrayList<>();
  private static final List<String> SLOW = new ArrayList<>();

  private record Hot(String name, Supplier<?> call, List<String> indexes) {}

  private static Map<String, List<String>> input(String... pairs) {
    Map<String, List<String>> input = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      input.computeIfAbsent(pairs[i], key -> new ArrayList<>()).add(pairs[i + 1]);
    return input;
  }

  private List<Hot> requests() {
    Dataset dataset = DATABASE.dataset();
    Card printed =
        dataset.catalog().cards().stream()
            .max(Comparator.comparingInt(c -> c.printings().size()))
            .orElseThrow();
    String largest =
        dataset.scale().formats().stream()
            .max(Comparator.comparingInt(FormatProfile::decks))
            .orElseThrow()
            .name();
    GeneratedRun run = dataset.run(largest, dataset.latestWindow());
    int played = 0;
    for (int c = 0; c < run.cardCount(); c++)
      if (run.deckCount(c) > run.deckCount(played)) played = c;
    String card = run.oracleId(played).toString();
    String set = printed.printings().getFirst().setCode();
    String nextCursor = catalog.search(CatalogQuery.parse(input(), false)).next_cursor();
    return List.of(
        new Hot(
            "cards, first page",
            () -> catalog.search(CatalogQuery.parse(input(), false)),
            List.of("card_name_page")),
        new Hot(
            "cards, next page",
            () -> catalog.search(CatalogQuery.parse(input("cursor", nextCursor), false)),
            List.of("card_name_page")),
        new Hot(
            "cards by set and rarity",
            () -> catalog.search(CatalogQuery.parse(input("set", set, "rarity", "rare"), false)),
            List.of()),
        new Hot(
            "cards on Arena",
            () -> catalog.search(CatalogQuery.parse(input("game", "arena"), false)),
            List.of()),
        new Hot(
            "cards by color and type",
            () ->
                catalog.search(CatalogQuery.parse(input("color", "R", "type", "creature"), false)),
            List.of()),
        new Hot(
            "cards by name",
            () -> catalog.search(CatalogQuery.parse(input("q", "warden", "in", "name"), false)),
            List.of()),
        new Hot(
            "cards by any text",
            () -> catalog.search(CatalogQuery.parse(input("q", "draw a card"), false)),
            List.of()),
        new Hot(
            "card detail", () -> catalog.detail(printed.oracleId().toString(), null), List.of()),
        new Hot(
            "printings of the most printed card",
            () ->
                catalog.printings(printed.oracleId().toString(), CatalogQuery.parse(input(), true)),
            List.of("printing_card_page")),
        new Hot(
            "rankings, default (Overall)",
            () -> rankings.rankings(RankingQuery.parse(input())),
            List.of()),
        new Hot(
            "rankings, largest format",
            () -> rankings.rankings(RankingQuery.parse(input("format", largest))),
            List.of()),
        new Hot(
            "rankings, largest format, page 40",
            () -> rankings.rankings(RankingQuery.parse(input("format", largest, "offset", "1000"))),
            List.of()),
        new Hot(
            "rankings, by price, risers, searched",
            () ->
                rankings.rankings(
                    RankingQuery.parse(
                        input("format", largest, "sort", "price", "view", "risers", "q", "of"))),
            List.of()),
        new Hot(
            "compare, every format", () -> compare.compare(CompareQuery.parse(input())), List.of()),
        new Hot(
            "commanders, EDH",
            () -> commanders.commanders(CommanderQuery.parse(input())),
            List.of()),
        new Hot(
            "decks of the most played card",
            () -> decks.decks(card, DeckQuery.parse(input("format", largest, "offset", "100"))),
            List.of()),
        new Hot("deck detail", () -> decks.deck(run.scoreRunId(), "0", null), List.of()));
  }

  @TestFactory
  Stream<DynamicTest> hotRequestsUseIndexesOnEveryGrowingTable() {
    // -Dmtg.plans.force=false shows the small dataset's natural plans, for diagnosis.
    boolean force =
        Boolean.parseBoolean(
            System.getProperty(
                "mtg.plans.force", Boolean.toString(!DATABASE.dataset().scale().isProduction())));
    REPORT.add("| Request | Statement | Execution ms | Planning ms | Sequential scans |");
    REPORT.add("| --- | --- | ---: | ---: | --- |");
    return requests().stream()
        .map(
            hot ->
                DynamicTest.dynamicTest(
                    hot.name(),
                    () -> {
                      List<Recorded> statements = recorder.record(hot.call()).statements();
                      assertThat(statements).as("statements recorded").isNotEmpty();
                      List<QueryPlan> plans = new ArrayList<>();
                      for (Recorded statement : statements)
                        if (QueryPlan.explainable(statement)) plans.add(explain(statement, force));
                      for (QueryPlan plan : plans)
                        REPORT.add(
                            String.format(
                                Locale.ROOT,
                                "| %s | `%s` | %.1f%s | %.1f | %s |",
                                hot.name(),
                                plan.summary().replace("|", "\\|"),
                                plan.executionMs(),
                                plan.executionMs() > SLOW_MS ? " (slow)" : "",
                                plan.planningMs(),
                                String.join(", ", plan.sequentialScans())));
                      for (QueryPlan plan : plans)
                        if (plan.executionMs() > SLOW_MS)
                          SLOW.add(hot.name() + ": " + plan.summary() + "\n" + plan.costliest(5));
                      for (QueryPlan plan : plans) {
                        assertThat(plan.sequentialScans())
                            .as("sequential scans of growing tables in %s", plan.summary())
                            .allMatch(SMALL_TABLES::contains);
                        assertThat(plan.executionMs()).as(plan.summary()).isLessThan(FAILING_MS);
                      }
                      for (String index : hot.indexes())
                        assertThat(plans)
                            .as("a plan reading " + index)
                            .anyMatch(p -> p.usesIndex(index));
                    }));
  }

  private QueryPlan explain(Recorded statement, boolean force) {
    try {
      return QueryPlan.explain(recorder.target(), statement, force);
    } catch (SQLException failure) {
      throw new IllegalStateException(failure);
    }
  }

  @AfterAll
  static void writeReport() throws IOException {
    var scale = DATABASE.dataset().scale();
    Path report = Path.of("target", "postgres-reports", "query-plans-" + scale.name() + ".md");
    Files.createDirectories(report.getParent());
    List<String> lines = new ArrayList<>();
    lines.add("# Hot query plans, " + scale.name() + " dataset");
    lines.add("");
    lines.add(
        String.format(
            Locale.ROOT,
            "%d cards, %d printings, %d windows of %d formats plus Overall; loaded in %d s.%s",
            DATABASE.dataset().catalog().cards().size(),
            DATABASE.dataset().catalog().printingCount(),
            scale.windows(),
            scale.formats().size(),
            DATABASE.loadTime().toSeconds(),
            scale.isProduction()
                ? ""
                : " Sequential scans disabled: plans show index availability, timings are not representative."));
    lines.add("");
    lines.addAll(REPORT);
    if (!SLOW.isEmpty()) {
      lines.add("");
      lines.add("## Slow statements and their costliest plan nodes");
      for (String slow : SLOW) {
        lines.add("");
        lines.add("```text");
        lines.add(slow);
        lines.add("```");
      }
    }
    Files.write(report, lines, StandardCharsets.UTF_8);
  }
}

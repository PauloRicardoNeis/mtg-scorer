package io.mtgscorer.api.rankings;

import static org.assertj.core.api.Assertions.assertThat;

import io.mtgscorer.api.rankings.RankingModels.RankedCard;
import io.mtgscorer.api.rankings.RankingModels.RankingPage;
import io.mtgscorer.api.testdata.Dataset;
import io.mtgscorer.api.testdata.GeneratedRun;
import io.mtgscorer.api.testdb.GeneratedDatabase;
import io.mtgscorer.api.testdb.PostgresTest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Card rankings at size: every reachable page of every format's active run, with each rank and rank
 * change checked against ranks computed from the generated scores (window functions, ties, NULLS
 * LAST, the previous window's run), and the orderings and filters walked page by page.
 */
@PostgresTest
class RankingRepositoryPostgresTests {
  @Autowired private RankingService rankings;

  private static final Dataset DATASET = GeneratedDatabase.get().dataset();

  static Stream<String> formats() {
    return DATASET.window(DATASET.latestWindow()).stream().map(GeneratedRun::formatName);
  }

  /**
   * The rows a sort or filter walk reads: enough pages to cross many offsets. Each page's cost
   * grows with its offset (G23 in docs/qa/gaps-and-risks.md), so only the rank walk goes to the
   * end.
   */
  static final int SHALLOW = 2_000;

  /** Every page the API serves (offsets up to its maximum), in order. */
  static List<RankedCard> walk(RankingService rankings, String... pairs) {
    return walk(rankings, RankingQuery.MAX_OFFSET + 100, pairs);
  }

  /** The pages holding the first {@code rows} rows, in order. */
  static List<RankedCard> walk(RankingService rankings, int rows, String... pairs) {
    List<RankedCard> cards = new ArrayList<>();
    int limit = 100;
    for (int offset = 0; offset < rows && offset <= RankingQuery.MAX_OFFSET; offset += limit) {
      RankingPage page = rankings.rankings(query(pairs, limit, offset));
      cards.addAll(page.items());
      if (offset + limit >= page.total()) break;
    }
    return cards;
  }

  static RankingQuery query(String[] pairs, int limit, int offset) {
    Map<String, List<String>> input = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      input.computeIfAbsent(pairs[i], key -> new ArrayList<>()).add(pairs[i + 1]);
    input.put("limit", List.of(Integer.toString(limit)));
    input.put("offset", List.of(Integer.toString(offset)));
    return RankingQuery.parse(input);
  }

  private static String method(GeneratedRun run) {
    return run.overall() ? "overall-grade" : "constructed-score";
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("formats")
  void ranksEveryScoredCardAsItsScoresAndThePreviousWindowSay(String format) {
    GeneratedRun run = DATASET.run(format, DATASET.latestWindow());
    GeneratedRun previous = DATASET.run(format, DATASET.latestWindow() - 1);
    Map<UUID, Long> ranks = RankOracle.cards(run, method(run), "score", false);
    Map<UUID, Long> before = RankOracle.cards(previous, method(run), "score", false);

    RankingPage first = rankings.rankings(query(new String[] {"format", format}, 25, 0));
    assertThat(first.score_run().score_run_id()).isEqualTo(run.scoreRunId());
    assertThat(first.previous_score_run_id()).isEqualTo(previous.scoreRunId());
    assertThat(first.total()).isEqualTo(ranks.size());
    long risers = 0;
    long fallers = 0;
    for (var entry : ranks.entrySet()) {
      Long then = before.get(entry.getKey());
      if (then != null && then > entry.getValue()) risers++;
      if (then != null && then < entry.getValue()) fallers++;
    }
    assertThat(first.view_counts().risers()).isEqualTo(risers);
    assertThat(first.view_counts().fallers()).isEqualTo(fallers);

    List<RankedCard> walked = walk(rankings, "format", format);
    assertThat(walked).extracting(RankedCard::oracle_id).doesNotHaveDuplicates();
    assertThat(walked).hasSize((int) Math.min(ranks.size(), RankingQuery.MAX_OFFSET + 100L));
    for (RankedCard card : walked) {
      assertThat(card.rank()).as(card.name()).isEqualTo(ranks.get(card.oracle_id()));
      Long then = before.get(card.oracle_id());
      assertThat(card.rank_change())
          .as(card.name())
          .isEqualTo(then == null ? null : (int) (then - ranks.get(card.oracle_id())));
    }
    assertDescending(walked, RankedCard::score);
    assertThat(walked).extracting(RankedCard::rank).isSorted();
  }

  @Test
  void ordersEverySortAcrossPagesWithMissingValuesLast() {
    Map<String, Function<RankedCard, Double>> keys = new LinkedHashMap<>();
    keys.put("decks", card -> (double) card.deck_count());
    keys.put("top_cuts", card -> number(card.top_cut_count()));
    keys.put("win_rate", RankedCard::win_rate_delta);
    keys.put("top_cut_lift", RankedCard::top_cut_lift);
    keys.put("trend", RankedCard::share_delta);
    keys.put("movement", card -> number(card.rank_change()));
    keys.put("price", RankedCard::price_usd);
    keys.put("value", RankedCard::score_per_usd);
    String format = largestFormat();
    for (var sort : keys.entrySet()) {
      List<RankedCard> walked = walk(rankings, SHALLOW, "format", format, "sort", sort.getKey());
      assertThat(walked)
          .as(sort.getKey())
          .extracting(RankedCard::oracle_id)
          .doesNotHaveDuplicates();
      assertDescending(walked, sort.getValue());
    }
    List<RankedCard> byName = walk(rankings, SHALLOW, "format", format, "sort", "name");
    assertThat(byName).extracting(RankedCard::oracle_id).doesNotHaveDuplicates();
  }

  @Test
  void filtersKeepEachCardsPlaceAndCountWhatTheyShow() {
    String format = largestFormat();
    GeneratedRun run = DATASET.run(format, DATASET.latestWindow());
    Map<UUID, Long> ranks = RankOracle.cards(run, "constructed-score", "score", false);
    for (String[] filters :
        List.of(
            new String[] {"q", "of"},
            new String[] {"q", "draw a card", "in", "text"},
            new String[] {"type", "creature"},
            new String[] {"color", "U", "color", "B"},
            new String[] {"view", "risers"},
            new String[] {"view", "fallers", "type", "instant"})) {
      String[] pairs =
          Stream.concat(Stream.of("format", format), Stream.of(filters)).toArray(String[]::new);
      RankingPage first = rankings.rankings(query(pairs, 1, 0));
      List<RankedCard> walked = walk(rankings, SHALLOW, pairs);
      assertThat(walked)
          .as(String.join(" ", filters))
          .hasSize((int) Math.min(first.total(), SHALLOW));
      assertThat(walked).extracting(RankedCard::oracle_id).doesNotHaveDuplicates();
      for (RankedCard card : walked) assertThat(card.rank()).isEqualTo(ranks.get(card.oracle_id()));
      if (filters[1].equals("risers"))
        assertThat(walked).allSatisfy(card -> assertThat(card.rank_change()).isPositive());
    }
  }

  @Test
  void aPinnedEarlierRunStillRanksWithoutDecksOrAPreviousRun() {
    String format = largestFormat();
    GeneratedRun earliest =
        DATASET.window(0).stream()
            .filter(r -> r.formatName().equals(format))
            .findFirst()
            .orElseThrow();
    RankingPage page =
        rankings.rankings(
            query(new String[] {"format", format, "score_run_id", earliest.scoreRunId()}, 100, 0));
    assertThat(page.previous_score_run_id()).isNull();
    assertThat(page.total())
        .isEqualTo(RankOracle.cards(earliest, "constructed-score", "score", false).size());
    assertThat(page.windows()).hasSize(DATASET.windows());
  }

  private static String largestFormat() {
    return DATASET.scale().formats().stream()
        .max(java.util.Comparator.comparingInt(f -> f.decks()))
        .orElseThrow()
        .name();
  }

  private static Double number(Integer value) {
    return value == null ? null : value.doubleValue();
  }

  /** Non-increasing where both are present, and nothing present after a missing value. */
  static <T> void assertDescending(List<T> items, Function<T, Double> key) {
    for (int i = 1; i < items.size(); i++) {
      Double previous = key.apply(items.get(i - 1));
      Double current = key.apply(items.get(i));
      if (previous == null) assertThat(current).as("after a missing value, item " + i).isNull();
      else if (current != null) assertThat(current).as("item " + i).isLessThanOrEqualTo(previous);
    }
  }
}

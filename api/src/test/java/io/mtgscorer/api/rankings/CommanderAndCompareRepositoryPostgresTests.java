package io.mtgscorer.api.rankings;

import static org.assertj.core.api.Assertions.assertThat;

import io.mtgscorer.api.rankings.RankingModels.CommanderPage;
import io.mtgscorer.api.rankings.RankingModels.ComparePage;
import io.mtgscorer.api.rankings.RankingModels.ComparedCard;
import io.mtgscorer.api.rankings.RankingModels.RankedCommander;
import io.mtgscorer.api.testdata.Dataset;
import io.mtgscorer.api.testdata.DatasetScale.FormatProfile;
import io.mtgscorer.api.testdata.GeneratedRun;
import io.mtgscorer.api.testdb.GeneratedDatabase;
import io.mtgscorer.api.testdb.PostgresTest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Commander rankings and the cross-format comparison, walked to their last page at size. */
@PostgresTest
class CommanderAndCompareRepositoryPostgresTests {
  @Autowired private CommanderService commanders;
  @Autowired private CompareService compare;

  private static final Dataset DATASET = GeneratedDatabase.get().dataset();

  private static Map<String, List<String>> input(String... pairs) {
    Map<String, List<String>> input = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      input.computeIfAbsent(pairs[i], key -> new ArrayList<>()).add(pairs[i + 1]);
    return input;
  }

  @Test
  void ranksEveryCommanderOfEveryCommanderFormatByItsDecks() {
    for (FormatProfile profile : DATASET.scale().formats()) {
      if (!profile.commander()) continue;
      GeneratedRun run = DATASET.run(profile.name(), DATASET.latestWindow());
      GeneratedRun previous = DATASET.run(profile.name(), DATASET.latestWindow() - 1);
      Map<String, Long> ranks = RankOracle.commanders(run);
      Map<String, Long> before = RankOracle.commanders(previous);
      List<RankedCommander> walked = new ArrayList<>();
      CommanderPage page;
      int offset = 0;
      do {
        page =
            commanders.commanders(
                CommanderQuery.parse(
                    input(
                        "format",
                        profile.name(),
                        "limit",
                        "37",
                        "offset",
                        Integer.toString(offset))));
        walked.addAll(page.items());
        offset += 37;
      } while (offset < page.total());
      assertThat(page.total()).as(profile.name()).isEqualTo(ranks.size());
      assertThat(page.previous_score_run_id()).isEqualTo(previous.scoreRunId());
      assertThat(walked)
          .extracting(RankedCommander::label)
          .doesNotHaveDuplicates()
          .hasSize(ranks.size());
      for (RankedCommander commander : walked) {
        assertThat(commander.rank()).as(commander.label()).isEqualTo(ranks.get(commander.label()));
        Long then = before.get(commander.label());
        assertThat(commander.rank_change())
            .isEqualTo(then == null ? null : (int) (then - ranks.get(commander.label())));
        assertThat(commander.commanders()).isNotEmpty();
      }
      RankingRepositoryPostgresTests.assertDescending(walked, c -> (double) c.deck_count());
      // A minimum leaves small samples out without moving anyone's place.
      int minimum = walked.get(walked.size() / 2).deck_count();
      CommanderPage filtered =
          commanders.commanders(
              CommanderQuery.parse(
                  input(
                      "format",
                      profile.name(),
                      "min_decks",
                      Integer.toString(minimum),
                      "limit",
                      "100")));
      assertThat(filtered.total())
          .isEqualTo(walked.stream().filter(c -> c.deck_count() >= minimum).count());
    }
  }

  @Test
  void comparesEveryCardRankedInAnyFormatWithItsRankInEach() {
    List<GeneratedRun> runs =
        DATASET.window(DATASET.latestWindow()).stream().filter(run -> !run.overall()).toList();
    Map<String, Map<UUID, Long>> ranks = new HashMap<>();
    Map<UUID, Integer> rankedIn = new HashMap<>();
    for (GeneratedRun run : runs) {
      Map<UUID, Long> format = RankOracle.cards(run, "constructed-score", "score", true);
      ranks.put(run.formatName(), format);
      format.keySet().forEach(card -> rankedIn.merge(card, 1, Integer::sum));
    }
    List<ComparedCard> walked = new ArrayList<>();
    ComparePage page;
    int offset = 0;
    do {
      page =
          compare.compare(
              CompareQuery.parse(input("limit", "200", "offset", Integer.toString(offset))));
      walked.addAll(page.items());
      offset += 200;
    } while (offset < page.total() && offset <= RankingQuery.MAX_OFFSET);
    assertThat(page.formats()).hasSize(runs.size());
    assertThat(page.total()).isEqualTo(rankedIn.size());
    assertThat(walked).extracting(ComparedCard::oracle_id).doesNotHaveDuplicates();
    for (ComparedCard card : walked) {
      assertThat(card.ranked_in()).isEqualTo(rankedIn.get(card.oracle_id()));
      card.formats()
          .forEach(
              (format, cell) ->
                  assertThat(cell.rank())
                      .as(card.name() + " in " + format)
                      .isEqualTo(ranks.get(format).get(card.oracle_id())));
    }
    RankingRepositoryPostgresTests.assertDescending(walked, ComparedCard::best_score);
    long everywhere = rankedIn.values().stream().filter(n -> n == runs.size()).count();
    assertThat(compare.compare(CompareQuery.parse(input("every", "true", "limit", "1"))).total())
        .isEqualTo(everywhere);
  }
}

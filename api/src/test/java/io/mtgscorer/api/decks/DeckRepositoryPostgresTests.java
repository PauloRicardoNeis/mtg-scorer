package io.mtgscorer.api.decks;

import static org.assertj.core.api.Assertions.assertThat;

import io.mtgscorer.api.decks.DeckModels.CardDeck;
import io.mtgscorer.api.decks.DeckModels.CardDeckPage;
import io.mtgscorer.api.decks.DeckModels.DeckCard;
import io.mtgscorer.api.decks.DeckModels.DeckDetail;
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

/** A card's decks walked through its whole position list, and deck lists read back whole. */
@PostgresTest
class DeckRepositoryPostgresTests {
  @Autowired private DeckService decks;

  private static final Dataset DATASET = GeneratedDatabase.get().dataset();

  private static DeckQuery query(String... pairs) {
    Map<String, List<String>> input = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) input.put(pairs[i], List.of(pairs[i + 1]));
    return DeckQuery.parse(input);
  }

  private static int mostPlayed(GeneratedRun run) {
    int best = 0;
    for (int c = 0; c < run.cardCount(); c++) if (run.deckCount(c) > run.deckCount(best)) best = c;
    return best;
  }

  @Test
  void walksEveryDeckOfTheMostPlayedCardInRunOrder() {
    for (FormatProfile profile : DATASET.scale().formats()) {
      GeneratedRun run = DATASET.run(profile.name(), DATASET.latestWindow());
      int card = mostPlayed(run);
      UUID oracle = run.oracleId(card);
      List<CardDeck> walked = new ArrayList<>();
      CardDeckPage page;
      int offset = 0;
      do {
        page =
            decks.decks(
                oracle.toString(),
                query(
                    "format", profile.name(), "limit", "100", "offset", Integer.toString(offset)));
        walked.addAll(page.items());
        offset += 100;
      } while (offset < page.total());
      assertThat(page.total()).as(profile.name()).isEqualTo(run.deckCount(card));
      int[] positions = run.deckPositions(card);
      short[] copies = run.deckCopies(card);
      assertThat(walked).hasSize(positions.length);
      for (int i = 0; i < positions.length; i++) {
        assertThat(walked.get(i).position()).isEqualTo(positions[i]);
        assertThat(walked.get(i).copies()).isEqualTo((int) copies[i]);
        GeneratedRun.Deck deck = run.decks().get(positions[i]);
        assertThat(walked.get(i).source_deck_id()).isEqualTo(deck.sourceDeckId());
        assertThat(walked.get(i).event().occurred_on()).isEqualTo(deck.occurredOn());
      }
    }
  }

  @Test
  void listsTheFormatsOfACardMostDecksFirst() {
    GeneratedRun run = DATASET.run("EDH", DATASET.latestWindow());
    UUID oracle = run.oracleId(mostPlayed(run));
    CardDeckPage page = decks.decks(oracle.toString(), query("limit", "1"));
    assertThat(page.formats()).isNotEmpty();
    assertThat(page.formats()).extracting(f -> -f.deck_count()).isSorted();
    assertThat(page.run().score_run_id()).isEqualTo(page.formats().getFirst().score_run_id());
  }

  @Test
  void readsDeckListsBackWithTheirCommandersAndReportedSideboards() {
    for (FormatProfile profile : DATASET.scale().formats()) {
      GeneratedRun run = DATASET.run(profile.name(), DATASET.latestWindow());
      int count = run.decks().size();
      for (int position : new int[] {0, count / 2, count - 1}) {
        GeneratedRun.Deck deck = run.decks().get(position);
        DeckDetail detail = decks.deck(run.scoreRunId(), Integer.toString(position), null);
        assertThat(detail.source_deck_id()).isEqualTo(deck.sourceDeckId());
        Map<UUID, Integer> main = new HashMap<>();
        List<UUID> commanders = new ArrayList<>();
        for (int c : deck.commanders()) commanders.add(run.oracleId(c));
        for (int i = 0; i < deck.mainboard().length; i++) {
          UUID id = run.oracleId(deck.mainboard()[i]);
          if (!commanders.contains(id)) main.put(id, (int) deck.mainboardCopies()[i]);
        }
        assertThat(detail.commanders())
            .extracting(DeckCard::oracle_id)
            .containsExactlyElementsOf(commanders);
        Map<UUID, Integer> shown = new HashMap<>();
        for (DeckCard card : detail.mainboard()) shown.put(card.oracle_id(), card.copies());
        assertThat(shown).as(profile.name() + " deck " + position).isEqualTo(main);
        if (deck.sideboard() == null) assertThat(detail.sideboard()).isNull();
        else
          assertThat(detail.sideboard())
              .extracting(DeckCard::oracle_id)
              .containsExactlyInAnyOrder(deck.sideboard());
      }
    }
  }
}

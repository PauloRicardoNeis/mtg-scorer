package io.mtgscorer.api.catalog;

import static io.mtgscorer.api.catalog.QueryParams.params;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.mtgscorer.api.catalog.CatalogModels.CardSummary;
import io.mtgscorer.api.catalog.CatalogModels.Printing;
import io.mtgscorer.api.error.CatalogProblem;
import io.mtgscorer.api.testdata.GeneratedCatalog;
import io.mtgscorer.api.testdata.GeneratedCatalog.Card;
import io.mtgscorer.api.testdb.GeneratedDatabase;
import io.mtgscorer.api.testdb.PostgresTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The catalog SQL at size: keyset pages walked to the end under each filter the UI sends, against
 * an expectation computed from the generated rows rather than from SQL. Order is the documented
 * contract, name key in byte order (COLLATE "C") then oracle id.
 */
@PostgresTest
class CatalogRepositoryPostgresTests {
  @Autowired private CatalogService service;

  private static final GeneratedCatalog CATALOG = GeneratedDatabase.get().dataset().catalog();

  /** Name keys compare as UTF-8 bytes, oracle ids as their canonical text. */
  static final Comparator<Card> KEYSET =
      Comparator.<Card, byte[]>comparing(
              card -> card.nameKey().getBytes(StandardCharsets.UTF_8),
              java.util.Arrays::compareUnsigned)
          .thenComparing(card -> card.oracleId().toString());

  /** Every card of the walk, page by page, with every page's cursor followed to the end. */
  private List<CardSummary> walk(int limit, String... filters) {
    List<CardSummary> cards = new ArrayList<>();
    String cursor = null;
    int pages = 0;
    do {
      var input = params(filters);
      input.put("limit", List.of(Integer.toString(limit)));
      if (cursor != null) input.put("cursor", List.of(cursor));
      var page = service.search(CatalogQuery.parse(input, false));
      assertThat(page.items()).hasSizeLessThanOrEqualTo(limit);
      if (page.next_cursor() != null) assertThat(page.items()).hasSize(limit);
      cards.addAll(page.items());
      cursor = page.next_cursor();
      assertThat(++pages).as("pages walked").isLessThan(CATALOG.cards().size() + 2);
    } while (cursor != null);
    return cards;
  }

  private static List<UUID> ids(List<CardSummary> cards) {
    return cards.stream().map(CardSummary::oracle_id).toList();
  }

  private static List<UUID> expected(Predicate<Card> matches) {
    return CATALOG.cards().stream().filter(matches).sorted(KEYSET).map(Card::oracleId).toList();
  }

  static Stream<Arguments> filters() {
    String commonSet =
        CATALOG.cards().stream()
            .flatMap(card -> card.printings().stream())
            .collect(
                Collectors.groupingBy(GeneratedCatalog.Printing::setCode, Collectors.counting()))
            .entrySet()
            .stream()
            .max(Map.Entry.comparingByValue())
            .orElseThrow()
            .getKey();
    Predicate<Card> any = card -> true;
    return Stream.of(
        Arguments.of("no filter", new String[0], any),
        Arguments.of(
            "set and rarity",
            new String[] {"set", commonSet, "rarity", "rare", "rarity", "mythic"},
            printing(
                p ->
                    p.setCode().equals(commonSet)
                        && Set.of("rare", "mythic").contains(p.rarity()))),
        Arguments.of(
            "game", new String[] {"game", "arena"}, printing(p -> p.games().contains("arena"))),
        Arguments.of(
            "any of two colors",
            new String[] {"color", "R", "color", "G"},
            (Predicate<Card>)
                card ->
                    card.colors() != null
                        && (card.colors().contains("R") || card.colors().contains("G"))),
        Arguments.of(
            "colorless",
            new String[] {"color", "C"},
            (Predicate<Card>) card -> card.colors() != null && card.colors().isEmpty()),
        Arguments.of(
            "color identity within",
            new String[] {"color_identity", "WU"},
            (Predicate<Card>)
                card ->
                    card.colorIdentity() != null
                        && Set.of("W", "U").containsAll(card.colorIdentity())));
  }

  private static Predicate<Card> printing(Predicate<GeneratedCatalog.Printing> condition) {
    return card -> card.printings().stream().anyMatch(condition);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("filters")
  void walksEveryPageInKeysetOrderWithNoDuplicateAndNoGap(
      String label, String[] filters, Predicate<Card> matches) {
    List<UUID> walked = ids(walk(100, filters));
    assertThat(walked).doesNotHaveDuplicates().containsExactlyElementsOf(expected(matches));
    // A small page size crosses many more cursors and must read the same list.
    if (walked.size() < 2_000) assertThat(ids(walk(7, filters))).isEqualTo(walked);
  }

  @Test
  void countsTheEligiblePrintingsOfEachCard() {
    String[] filters = {"game", "mtgo", "rarity", "common"};
    Map<UUID, Card> cards =
        CATALOG.cards().stream().collect(Collectors.toMap(Card::oracleId, Function.identity()));
    for (CardSummary summary : walk(100, filters)) {
      long eligible =
          cards.get(summary.oracle_id()).printings().stream()
              .filter(p -> p.games().contains("mtgo") && p.rarity().equals("common"))
              .count();
      assertThat(summary.eligible_printing_count()).isEqualTo(eligible);
      assertThat(summary.preview_printing().games()).contains("mtgo");
    }
  }

  @Test
  void typeAndTextFiltersPageConsistently() {
    for (String[] filters :
        List.of(
            new String[] {"type", "creature"},
            new String[] {"type", "land", "color_identity", "G"},
            new String[] {"q", "of the", "in", "name"},
            new String[] {"q", "draw a card"},
            new String[] {"q", "jötun"})) {
      List<CardSummary> walked = walk(100, filters);
      assertThat(ids(walked)).as(String.join(" ", filters)).doesNotHaveDuplicates();
      assertThat(ids(walk(9, filters))).as(String.join(" ", filters)).isEqualTo(ids(walked));
    }
    assertThat(walk(100, "type", "creature"))
        .isNotEmpty()
        .allSatisfy(card -> assertThat(card.type_line()).contains("Creature"));
    // Names beyond ASCII match through their name keys.
    assertThat(walk(100, "q", "jötun", "in", "name"))
        .isNotEmpty()
        .allSatisfy(card -> assertThat(card.name()).contains("Jötun"));
  }

  @Test
  void showsTheFrontFaceCostAndEveryFaceTypeOfADoubleFacedCard() {
    Card card =
        CATALOG.cards().stream()
            .filter(c -> c.layout().equals("transform") && c.faces().getFirst().manaCost() != null)
            .findFirst()
            .orElseThrow();
    var detail = service.detail(card.oracleId().toString(), null);
    assertThat(detail.faces())
        .extracting(f -> f.name())
        .containsExactly(card.faces().get(0).name(), card.faces().get(1).name());
    assertThat(detail.mana_cost()).isNull();
    CardSummary summary =
        walk(100, "q", card.nameKey(), "in", "name").stream()
            .filter(s -> s.oracle_id().equals(card.oracleId()))
            .findFirst()
            .orElseThrow();
    assertThat(summary.mana_cost()).isEqualTo(card.faces().getFirst().manaCost());
    assertThat(summary.type_line()).isEqualTo(card.shownTypeLine());
  }

  @Test
  void walksEveryPrintingOfTheMostPrintedCard() {
    Card card =
        CATALOG.cards().stream()
            .max(Comparator.comparingInt(c -> c.printings().size()))
            .orElseThrow();
    List<UUID> all = printings(card, 100);
    assertThat(all)
        .doesNotHaveDuplicates()
        .containsExactlyInAnyOrderElementsOf(
            card.printings().stream().map(GeneratedCatalog.Printing::scryfallId).toList());
    assertThat(printings(card, 6)).isEqualTo(all);
    // English paper printings come first.
    var first =
        service.printings(
            card.oracleId().toString(), CatalogQuery.parse(params("limit", "1"), true));
    assertThat(first.items().getFirst().language()).isEqualTo("en");
  }

  private List<UUID> printings(Card card, int limit) {
    List<UUID> ids = new ArrayList<>();
    Set<String> cursors = new HashSet<>();
    String cursor = null;
    do {
      var input = params("limit", Integer.toString(limit));
      if (cursor != null) input.put("cursor", List.of(cursor));
      var page = service.printings(card.oracleId().toString(), CatalogQuery.parse(input, true));
      page.items().stream().map(Printing::scryfall_id).forEach(ids::add);
      cursor = page.next_cursor();
      assertThat(cursor == null || cursors.add(cursor)).as("cursor repeats").isTrue();
    } while (cursor != null);
    return ids;
  }

  @Test
  void anUnknownCardIsNotFound() {
    assertThatThrownBy(() -> service.detail(UUID.randomUUID().toString(), null))
        .isInstanceOf(CatalogProblem.class);
  }
}

package io.mtgscorer.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.mtgscorer.api.error.CatalogProblem;
import io.mtgscorer.api.rankings.RankingQuery;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Catalog and ranking queries normalize every valid request and refuse everything else. */
class QueryParsingProperties {
  private static final List<String> WUBRG = List.of("W", "U", "B", "R", "G");

  @Provide
  Arbitrary<Map<String, List<String>>> cardParameters() {
    return PropertyArbitraries.cardParameters();
  }

  @Property
  void validCardSearchesComeBackSortedDistinctAndNormalized(
      @ForAll("cardParameters") Map<String, List<String>> parameters) {
    CatalogQuery query = CatalogQuery.parse(parameters, false);

    assertThat(query.sets()).isSorted().doesNotHaveDuplicates();
    assertThat(query.sets())
        .containsExactlyInAnyOrderElementsOf(
            parameters.getOrDefault("set", List.of()).stream().distinct().toList());
    assertThat(query.rarities()).isSorted().doesNotHaveDuplicates();
    // Colors keep WUBRG order, then colorless.
    assertThat(query.colors())
        .isEqualTo(
            CatalogQuery.COLORS.stream()
                .filter(parameters.getOrDefault("color", List.of())::contains)
                .toList());
    // Types keep the filter's order.
    assertThat(query.types())
        .isEqualTo(
            CatalogQuery.TYPES.stream()
                .filter(parameters.getOrDefault("type", List.of())::contains)
                .toList());
    if (query.colorIdentity() != null && !query.colorIdentity().equals("C"))
      assertThat(query.colorIdentity())
          .isEqualTo(
              String.join(
                  "",
                  WUBRG.stream()
                      .filter(parameters.get("color_identity").getFirst()::contains)
                      .toList()));
    if (query.q() != null) {
      assertThat(query.q()).isNotEmpty();
      assertThat(NameKey.normalize(query.q())).isEqualTo(query.q());
    }
    assertThat(query.limit()).isBetween(1, 100);
  }

  @Property
  void parsingIsBlindToTheOrderOfRepeatedValues(
      @ForAll("cardParameters") Map<String, List<String>> parameters) {
    Map<String, List<String>> reversed = new LinkedHashMap<>();
    parameters.forEach((key, values) -> reversed.put(key, new ArrayList<>(values).reversed()));
    assertThat(CatalogQuery.parse(reversed, false))
        .isEqualTo(CatalogQuery.parse(parameters, false));
  }

  @Provide
  Arbitrary<Map<String, List<String>>> anyCardParameters() {
    return anyParameters(CatalogQuery.CARD_PARAMETERS);
  }

  @Provide
  Arbitrary<Map<String, List<String>>> anyRankingParameters() {
    return anyParameters(RankingQuery.PARAMETERS);
  }

  /** Known and unknown names with arbitrary, repeated or missing values. */
  private static Arbitrary<Map<String, List<String>>> anyParameters(Set<String> known) {
    Arbitrary<String> names =
        Arbitraries.oneOf(
            Arbitraries.of(known.stream().sorted().toList()),
            Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(6));
    Arbitrary<String> values =
        Arbitraries.oneOf(
            Arbitraries.strings().ofMaxLength(12),
            Arbitraries.of(
                Stream.of(
                        CatalogQuery.RARITIES.stream(),
                        CatalogQuery.GAMES.stream(),
                        CatalogQuery.COLORS.stream(),
                        CatalogQuery.TYPES.stream(),
                        CatalogQuery.SEARCH_IN.stream(),
                        CatalogQuery.MATCHES.stream(),
                        RankingQuery.SORTS.stream(),
                        RankingQuery.ORDERS.stream(),
                        RankingQuery.VIEWS.stream(),
                        Stream.of("0", "1", "100", "101", "10000", "10001", "-1", "WU", "C", "m11"))
                    .flatMap(s -> s)
                    .toList()),
            Arbitraries.integers().between(-5, 200_000).map(String::valueOf));
    return Arbitraries.maps(names, values.list().ofMinSize(1).ofMaxSize(3)).ofMaxSize(6);
  }

  @Property
  void anyCardRequestIsParsedOrRefusedAsAnInvalidQuery(
      @ForAll("anyCardParameters") Map<String, List<String>> parameters) {
    for (boolean printings : List.of(false, true)) {
      Throwable error = catchThrowable(() -> CatalogQuery.parse(parameters, printings));
      if (error == null) continue;
      assertThat(error)
          .isInstanceOfSatisfying(
              CatalogProblem.class,
              problem -> assertThat(problem.code()).isEqualTo("invalid_query"));
    }
  }

  @Property
  void anyRankingRequestIsParsedWithinBoundsOrRefusedAsAnInvalidQuery(
      @ForAll("anyRankingParameters") Map<String, List<String>> parameters) {
    RankingQuery query;
    try {
      query = RankingQuery.parse(parameters);
    } catch (CatalogProblem problem) {
      assertThat(problem.code()).isEqualTo("invalid_query");
      return;
    }
    assertThat(RankingQuery.SORTS).contains(query.sort());
    assertThat(RankingQuery.ORDERS).contains(query.order());
    assertThat(RankingQuery.VIEWS).contains(query.view());
    assertThat(CatalogQuery.SEARCH_IN).contains(query.in());
    assertThat(query.limit()).isBetween(1, 100);
    assertThat(query.offset()).isBetween(0, RankingQuery.MAX_OFFSET);
    assertThat(query.colors())
        .isEqualTo(
            CatalogQuery.COLORS.stream()
                .filter(parameters.getOrDefault("color", List.of())::contains)
                .toList());
    if (!parameters.containsKey("order"))
      assertThat(query.order()).isEqualTo(query.sort().equals("name") ? "asc" : "desc");
    if (query.q() != null) assertThat(NameKey.normalize(query.q())).isEqualTo(query.q());
  }

  @Property
  void aValueOutsideItsVocabularyIsAnInvalidQuery(
      @ForAll("vocabularies") String parameter, @ForAll("words") String value) {
    Set<String> allowed =
        switch (parameter) {
          case "rarity" -> CatalogQuery.RARITIES;
          case "game" -> CatalogQuery.GAMES;
          case "color" -> Set.copyOf(CatalogQuery.COLORS);
          case "type" -> Set.copyOf(CatalogQuery.TYPES);
          case "color_match", "type_match" -> Set.copyOf(CatalogQuery.MATCHES);
          default -> Set.copyOf(CatalogQuery.SEARCH_IN);
        };
    Map<String, List<String>> input = Map.of(parameter, List.of(value));
    Throwable error = catchThrowable(() -> CatalogQuery.parse(input, false));
    if (allowed.contains(value)) assertThat(error).isNull();
    else
      assertThat(error)
          .isInstanceOfSatisfying(
              CatalogProblem.class,
              problem -> assertThat(problem.code()).isEqualTo("invalid_query"));
  }

  @Provide
  Arbitrary<String> vocabularies() {
    return Arbitraries.of("rarity", "game", "color", "color_match", "type", "type_match", "in");
  }

  @Provide
  Arbitrary<String> words() {
    return Arbitraries.oneOf(
        Arbitraries.strings().alpha().ofMaxLength(12),
        Arbitraries.of(
            "common", "Common", "paper", "W", "w", "creature", "name", "any", "all", "all "));
  }
}

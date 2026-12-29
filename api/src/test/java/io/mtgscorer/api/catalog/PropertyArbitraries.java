package io.mtgscorer.api.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;

/** Generators of request parameters and keys for the property tests (SYNTHETIC values). */
public final class PropertyArbitraries {
  private PropertyArbitraries() {}

  /**
   * Name-like text: ASCII letters and whitespace, accented and full-width letters, combining marks
   * and the separators name-key v1 treats specially.
   */
  public static Arbitrary<String> names(int maxLength) {
    return Arbitraries.strings()
        .withCharRange('A', 'Z')
        .withCharRange('a', 'z')
        .withChars(" \t\r\n\f\u000b/-',")
        .withCharRange('À', 'ſ')
        .withCharRange('̀', '̐')
        .withChars(' ', '　', '\u0085', ' ', 'ﬁ')
        .withCharRange('Ａ', 'Ｚ')
        .ofMaxLength(maxLength);
  }

  public static Arbitrary<String> uuids() {
    return Arbitraries.randomValue(random -> new UUID(random.nextLong(), random.nextLong()))
        .map(UUID::toString);
  }

  public static Arbitrary<String> snapshotIds() {
    return Arbitraries.strings()
        .withCharRange('a', 'z')
        .numeric()
        .withChars('-')
        .ofMinLength(1)
        .ofMaxLength(24)
        .filter(id -> id.charAt(0) != '-');
  }

  public static Arbitrary<String> colorIdentities() {
    Arbitrary<String> colors =
        Arbitraries.of('W', 'U', 'B', 'R', 'G')
            .set()
            .ofMinSize(1)
            .map(set -> set.stream().map(String::valueOf).collect(Collectors.joining()));
    return Arbitraries.oneOf(colors, Arbitraries.just("C"));
  }

  /** Valid card-search parameters as Spring binds them, each present or absent. */
  public static Arbitrary<Map<String, List<String>>> cardParameters() {
    Arbitrary<Map<String, List<String>>> text =
        Combinators.combine(
                names(30).injectNull(0.3),
                Arbitraries.of(CatalogQuery.SEARCH_IN).injectNull(0.4),
                Arbitraries.of(CatalogQuery.GAMES).injectNull(0.6),
                Arbitraries.of(CatalogQuery.MATCHES).injectNull(0.6),
                Arbitraries.of(CatalogQuery.MATCHES).injectNull(0.6))
            .as(
                (q, in, game, colorMatch, typeMatch) -> {
                  Map<String, List<String>> map = new LinkedHashMap<>();
                  scalar(map, "q", q);
                  scalar(map, "in", in);
                  scalar(map, "game", game);
                  scalar(map, "color_match", colorMatch);
                  scalar(map, "type_match", typeMatch);
                  return map;
                });
    Arbitrary<Map<String, List<String>>> lists =
        Combinators.combine(
                Arbitraries.strings()
                    .withCharRange('a', 'z')
                    .numeric()
                    .ofMinLength(2)
                    .ofMaxLength(8)
                    .list()
                    .ofMaxSize(4),
                Arbitraries.of(CatalogQuery.RARITIES).list().ofMaxSize(6),
                Arbitraries.of(CatalogQuery.COLORS).list().ofMaxSize(6),
                Arbitraries.of(CatalogQuery.TYPES).list().ofMaxSize(4),
                colorIdentities().injectNull(0.6))
            .as(
                (sets, rarities, colors, types, identity) -> {
                  Map<String, List<String>> map = new LinkedHashMap<>();
                  repeated(map, "set", sets);
                  repeated(map, "rarity", rarities);
                  repeated(map, "color", colors);
                  repeated(map, "type", types);
                  scalar(map, "color_identity", identity);
                  return map;
                });
    Arbitrary<Map<String, List<String>>> paging =
        Combinators.combine(
                Arbitraries.integers().between(1, 100).injectNull(0.5),
                snapshotIds().injectNull(0.5))
            .as(
                (limit, snapshot) -> {
                  Map<String, List<String>> map = new LinkedHashMap<>();
                  scalar(map, "limit", limit == null ? null : String.valueOf(limit));
                  scalar(map, "catalog_snapshot_id", snapshot);
                  return map;
                });
    return Combinators.combine(text, lists, paging)
        .as(
            (a, b, c) -> {
              Map<String, List<String>> map = new LinkedHashMap<>(a);
              map.putAll(b);
              map.putAll(c);
              return map;
            });
  }

  private static void scalar(Map<String, List<String>> map, String key, String value) {
    if (value != null) map.put(key, List.of(value));
  }

  private static void repeated(Map<String, List<String>> map, String key, List<String> values) {
    if (!values.isEmpty()) map.put(key, new ArrayList<>(values));
  }
}

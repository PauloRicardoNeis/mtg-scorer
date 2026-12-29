package io.mtgscorer.api.rankings;

import io.mtgscorer.api.testdata.GeneratedRun;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ranks computed in Java from the generated values, the way SQL's {@code rank() OVER (ORDER BY v
 * DESC NULLS LAST)} defines them: one plus the number of strictly better values, ties sharing a
 * place, missing values tied after every present one.
 */
final class RankOracle {
  private RankOracle() {}

  /**
   * Each scored card's rank by the method's output; with {@code presentOnly}, NULLs are left out.
   */
  static Map<UUID, Long> cards(
      GeneratedRun run, String method, String output, boolean presentOnly) {
    List<UUID> ids = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    for (int c = 0; c < run.cardCount(); c++) {
      if (!run.scored(c)) continue;
      Double value = run.score(method, output, c);
      if (presentOnly && value == null) continue;
      ids.add(run.oracleId(c));
      values.add(value);
    }
    return ranks(ids, values);
  }

  /** Each commander archetype's rank by its decks, keyed by label. */
  static Map<String, Long> commanders(GeneratedRun run) {
    List<String> labels = new ArrayList<>();
    List<Double> values = new ArrayList<>();
    for (GeneratedRun.Archetype archetype : run.archetypes())
      if (archetype.commanders().length > 0) {
        labels.add(archetype.label());
        values.add((double) archetype.deckCount());
      }
    return ranks(labels, values);
  }

  private static <K> Map<K, Long> ranks(List<K> keys, List<Double> values) {
    List<Double> present = values.stream().filter(v -> v != null).sorted().toList();
    Map<K, Long> ranks = new HashMap<>();
    for (int i = 0; i < keys.size(); i++) {
      Double value = values.get(i);
      long better = value == null ? present.size() : present.size() - upperBound(present, value);
      ranks.put(keys.get(i), better + 1);
    }
    return ranks;
  }

  /** The number of sorted values at or below {@code value}. */
  private static int upperBound(List<Double> sorted, double value) {
    int low = 0;
    int high = sorted.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (sorted.get(middle) <= value) low = middle + 1;
      else high = middle;
    }
    return low;
  }
}

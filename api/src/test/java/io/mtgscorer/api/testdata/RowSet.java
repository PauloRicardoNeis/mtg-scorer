package io.mtgscorer.api.testdata;

import java.util.List;

/**
 * The rows of one table, as a publisher writes them: named columns and values in that order. The
 * values are {@code String}, boxed numbers, {@code Boolean}, {@code UUID}, {@code LocalDate},
 * {@code OffsetDateTime}, {@link Json}, arrays of those, or {@code null}. Rows are produced lazily,
 * so a large run is never held as rows in memory.
 *
 * @param table the schema-qualified table, e.g. {@code scores.score_run_card}
 * @param countLabel the publication header's {@code row_counts} label, or null when uncounted
 */
public record RowSet(
    String table, String countLabel, List<String> columns, Iterable<Object[]> rows) {

  /** A {@code jsonb} value, already serialized. */
  public record Json(String text) {}
}

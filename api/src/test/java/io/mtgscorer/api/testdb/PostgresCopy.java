package io.mtgscorer.api.testdb;

import io.mtgscorer.api.testdata.RowSet;
import io.mtgscorer.api.testdata.RowSet.Json;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.postgresql.copy.CopyIn;
import org.postgresql.copy.CopyManager;
import org.postgresql.core.BaseConnection;

/**
 * Bulk loading through {@code COPY ... FROM STDIN} in text format. Only the columns the table has
 * at the database's current migration are written, so one generated dataset loads at any schema
 * version: a column a later migration adds is simply left out on an earlier one.
 */
final class PostgresCopy {
  private static final int FLUSH_CHARS = 1 << 20;

  private PostgresCopy() {}

  /** The table's columns, or an empty set when the table does not exist (yet). */
  static Set<String> columns(Connection connection, String table) throws SQLException {
    String[] parts = table.split("\\.");
    Set<String> columns = new LinkedHashSet<>();
    try (PreparedStatement query =
        connection.prepareStatement(
            "SELECT column_name FROM information_schema.columns"
                + " WHERE table_schema=? AND table_name=? ORDER BY ordinal_position")) {
      query.setString(1, parts[0]);
      query.setString(2, parts[1]);
      try (ResultSet rows = query.executeQuery()) {
        while (rows.next()) columns.add(rows.getString(1));
      }
    }
    return columns;
  }

  /** The rows a copy would write: zero for a table the schema does not have. */
  static long count(Connection connection, RowSet rows) throws SQLException {
    if (columns(connection, rows.table()).isEmpty()) return 0;
    long count = 0;
    for (Object[] ignored : rows.rows()) count++;
    return count;
  }

  /** Copies the rows into the table; returns the rows written, or -1 when the table is absent. */
  static long copy(Connection connection, RowSet rows) throws SQLException {
    Set<String> present = columns(connection, rows.table());
    if (present.isEmpty()) return -1;
    List<Integer> kept = new ArrayList<>();
    List<String> names = new ArrayList<>();
    for (int i = 0; i < rows.columns().size(); i++)
      if (present.contains(rows.columns().get(i))) {
        kept.add(i);
        names.add(rows.columns().get(i));
      }
    CopyManager manager = new CopyManager(connection.unwrap(BaseConnection.class));
    CopyIn copy =
        manager.copyIn("COPY " + rows.table() + " (" + String.join(",", names) + ") FROM STDIN");
    long written = 0;
    StringBuilder buffer = new StringBuilder(FLUSH_CHARS + 4096);
    try {
      for (Object[] row : rows.rows()) {
        for (int k = 0; k < kept.size(); k++) {
          if (k > 0) buffer.append('\t');
          field(buffer, row[kept.get(k)]);
        }
        buffer.append('\n');
        written++;
        if (buffer.length() >= FLUSH_CHARS) flush(copy, buffer);
      }
      flush(copy, buffer);
      copy.endCopy();
    } finally {
      if (copy.isActive()) copy.cancelCopy();
    }
    return written;
  }

  private static void flush(CopyIn copy, StringBuilder buffer) throws SQLException {
    byte[] bytes = buffer.toString().getBytes(StandardCharsets.UTF_8);
    copy.writeToCopy(bytes, 0, bytes.length);
    buffer.setLength(0);
  }

  private static void field(StringBuilder out, Object value) {
    if (value == null) {
      out.append("\\N");
      return;
    }
    escape(out, literal(value));
  }

  /** The value's PostgreSQL input text, before COPY's own escaping. */
  private static String literal(Object value) {
    return switch (value) {
      case String text -> text;
      case Json json -> json.text();
      case Boolean flag -> flag ? "t" : "f";
      case BigDecimal decimal -> decimal.toPlainString();
      case int[] numbers -> array(numbers.length, i -> Integer.toString(numbers[i]));
      case short[] numbers -> array(numbers.length, i -> Short.toString(numbers[i]));
      case UUID[] ids -> array(ids.length, i -> ids[i] == null ? "NULL" : ids[i].toString());
      case String[] texts -> array(texts.length, i -> quoted(texts[i]));
      default -> value.toString();
    };
  }

  private static String array(int size, java.util.function.IntFunction<String> element) {
    StringBuilder out = new StringBuilder(size * 8 + 2).append('{');
    for (int i = 0; i < size; i++) {
      if (i > 0) out.append(',');
      out.append(element.apply(i));
    }
    return out.append('}').toString();
  }

  private static String quoted(String text) {
    if (text == null) return "NULL";
    return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  private static void escape(StringBuilder out, String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> out.append(c);
      }
    }
  }
}

package io.mtgscorer.api.testdb;

import io.mtgscorer.api.testdb.StatementRecorder.Binding;
import io.mtgscorer.api.testdb.StatementRecorder.Recorded;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.sql.DataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A recorded statement's executed plan: {@code EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)} replayed
 * with the same bindings, in a transaction that is rolled back. With {@code forceIndexes} the
 * planner is told to avoid sequential scans, which on a small dataset asks "can this query use an
 * index at all?": a sequential scan that remains is a scan no index serves.
 */
public record QueryPlan(String sql, double planningMs, double executionMs, List<Node> nodes) {

  /** One plan node: its type, the relation and index it reads, and its actual cost. */
  public record Node(String type, String relation, String index, double totalMs, double rows) {}

  private static final JsonMapper JSON = JsonMapper.builder().build();

  public static QueryPlan explain(DataSource source, Recorded statement, boolean forceIndexes)
      throws SQLException {
    try (Connection connection = source.getConnection()) {
      boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      try {
        if (forceIndexes)
          try (Statement setting = connection.createStatement()) {
            setting.execute("SET LOCAL enable_seqscan = off");
          }
        String json;
        try (PreparedStatement explain =
            connection.prepareStatement(
                "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + statement.sql())) {
          for (Binding binding : statement.bindings())
            binding.method().invoke(explain, binding.arguments());
          try (ResultSet row = explain.executeQuery()) {
            row.next();
            json = row.getString(1);
          }
        }
        JsonNode root = JSON.readTree(json).get(0);
        List<Node> nodes = new ArrayList<>();
        walk(root.get("Plan"), nodes);
        return new QueryPlan(
            statement.sql(),
            root.path("Planning Time").asDouble(),
            root.path("Execution Time").asDouble(),
            List.copyOf(nodes));
      } catch (IllegalAccessException | InvocationTargetException replay) {
        throw new SQLException("Could not replay a binding of " + statement.sql(), replay);
      } finally {
        connection.rollback();
        connection.setAutoCommit(autoCommit);
      }
    }
  }

  /** Whether a statement only reads, and so can be explained with ANALYZE without side effects. */
  public static boolean explainable(Recorded statement) {
    String sql = statement.sql().stripLeading().toLowerCase(Locale.ROOT);
    return sql.startsWith("select") || sql.startsWith("with");
  }

  private static void walk(JsonNode node, List<Node> nodes) {
    double loops = Math.max(1, node.path("Actual Loops").asDouble(1));
    nodes.add(
        new Node(
            node.path("Node Type").asString(),
            node.path("Relation Name").isMissingNode()
                ? null
                : node.path("Relation Name").asString(),
            node.path("Index Name").isMissingNode() ? null : node.path("Index Name").asString(),
            node.path("Actual Total Time").asDouble() * loops,
            node.path("Actual Rows").asDouble() * loops));
    for (JsonNode child : node.path("Plans")) walk(child, nodes);
  }

  /** Relations read by a sequential scan. */
  public List<String> sequentialScans() {
    return nodes.stream()
        .filter(node -> node.type().equals("Seq Scan"))
        .map(Node::relation)
        .distinct()
        .toList();
  }

  public boolean usesIndex(String index) {
    return nodes.stream().anyMatch(node -> index.equals(node.index()));
  }

  /** The nodes that took longest, one per line: type, relation or index, time and rows. */
  public String costliest(int count) {
    return nodes.stream()
        .sorted(java.util.Comparator.comparingDouble(Node::totalMs).reversed())
        .limit(count)
        .map(
            node ->
                String.format(
                    Locale.ROOT,
                    "%10.1f ms %10.0f rows  %s %s",
                    node.totalMs(),
                    node.rows(),
                    node.type(),
                    node.index() != null
                        ? node.index()
                        : node.relation() != null ? node.relation() : ""))
        .collect(java.util.stream.Collectors.joining("\n"));
  }

  /** The statement's first line, shortened, for reports. */
  public String summary() {
    String flat = sql.replaceAll("\\s+", " ").strip();
    return flat.length() > 160 ? flat.substring(0, 157) + "..." : flat;
  }
}

package io.mtgscorer.api.testdb;

import io.mtgscorer.api.testdata.Dataset.Prices;
import io.mtgscorer.api.testdata.GeneratedCatalog;
import io.mtgscorer.api.testdata.GeneratedRun;
import io.mtgscorer.api.testdata.RowSet;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes generated data the way the Python publishers do: through the guarded functions of V1
 * and V4 (begin, load while staging, promote), so promotion checks every invariant on the generated
 * rows, and with the active pointers moving exactly as in production. Runs as the migration owner,
 * one transaction per publication.
 */
public final class DatasetPublisher {
  /** The {@code row_counts} labels promotion checks, at any schema version. */
  private static final List<String> RUN_LABELS =
      List.of("cards", "methods", "scores", "inputs", "card_archetypes", "archetypes", "decks");

  private final Connection connection;
  private final JsonMapper json = JsonMapper.builder().build();

  public DatasetPublisher(Connection connection) {
    this.connection = connection;
  }

  public void publishCatalog(GeneratedCatalog catalog) throws SQLException {
    boolean autoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      UUID attempt = attempt(catalog.snapshotId());
      try (PreparedStatement begin =
          connection.prepareStatement(
              "SELECT catalog.begin_publication(?::jsonb,?::jsonb,?,"
                  + "(SELECT catalog_snapshot_id FROM catalog.active_catalog))")) {
        begin.setString(1, catalog.header(json));
        begin.setString(2, catalog.manifest(json));
        begin.setObject(3, attempt);
        begin.execute();
      }
      for (RowSet rows : catalog.rowSets()) PostgresCopy.copy(connection, rows);
      call("SELECT catalog.promote_publication(?)", attempt);
      connection.commit();
    } catch (SQLException | RuntimeException failure) {
      connection.rollback();
      throw failure;
    } finally {
      connection.setAutoCommit(autoCommit);
    }
  }

  /** Publishes the run as its own file version states it. */
  public void publishRun(GeneratedRun run) throws SQLException {
    publishRun(run, run.schemaVersion());
  }

  /**
   * Publishes the run under {@code schemaVersion}, writing the tables and columns the current
   * schema has; the header counts what was written, as a file of that version would.
   */
  public void publishRun(GeneratedRun run, String schemaVersion) throws SQLException {
    boolean autoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      List<RowSet> sets = run.rowSets();
      Map<String, Long> counts = new LinkedHashMap<>();
      for (RowSet rows : sets)
        if (rows.countLabel() != null)
          counts.merge(rows.countLabel(), PostgresCopy.count(connection, rows), Long::sum);
      counts.keySet().retainAll(RUN_LABELS);
      UUID attempt = attempt(run.scoreRunId());
      try (PreparedStatement begin =
          connection.prepareStatement(
              "SELECT scores.begin_score_publication(?::jsonb,?,"
                  + "(SELECT score_run_id FROM scores.active_score_run"
                  + " WHERE source='topdeck' AND format_name=?))")) {
        begin.setString(1, run.header(json, schemaVersion, counts));
        begin.setObject(2, attempt);
        begin.setString(3, run.formatName());
        begin.execute();
      }
      List<String> loaded = new java.util.ArrayList<>();
      for (RowSet rows : sets)
        if (PostgresCopy.copy(connection, rows) >= 0) loaded.add(rows.table());
      // As score_postgres.py does: fresh statistics before promotion, or the planner takes a new
      // run for one row and its checks become nested loops over the whole run.
      try (Statement statement = connection.createStatement()) {
        statement.execute("ANALYZE " + String.join(",", loaded));
      }
      call("SELECT scores.promote_score_publication(?)", attempt);
      connection.commit();
    } catch (SQLException | RuntimeException failure) {
      connection.rollback();
      throw failure;
    } finally {
      connection.setAutoCommit(autoCommit);
    }
  }

  /** A price snapshot and the active pointer to it, in one transaction, as V6 prescribes. */
  public void publishPrices(Prices prices) throws SQLException {
    boolean autoCommit = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      for (RowSet rows : prices.rowSets()) PostgresCopy.copy(connection, rows);
      try (PreparedStatement pointer =
          connection.prepareStatement(
              "INSERT INTO prices.active_price_snapshot VALUES(true,?)"
                  + " ON CONFLICT(singleton) DO UPDATE SET price_snapshot_id=EXCLUDED.price_snapshot_id")) {
        pointer.setString(1, prices.snapshotId());
        pointer.execute();
      }
      connection.commit();
    } catch (SQLException | RuntimeException failure) {
      connection.rollback();
      throw failure;
    } finally {
      connection.setAutoCommit(autoCommit);
    }
  }

  /** Planner statistics for every published table, as the publishers refresh them. */
  public void analyze() throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute("ANALYZE");
    }
  }

  /** The schema's latest applied migration version, e.g. 10. */
  public int schemaVersion() throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet row =
            statement.executeQuery(
                "SELECT max(version::int) FROM flyway_schema_history WHERE success")) {
      row.next();
      return row.getInt(1);
    }
  }

  private void call(String sql, UUID attempt) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setObject(1, attempt);
      statement.execute();
    }
  }

  private static UUID attempt(String id) {
    return UUID.nameUUIDFromBytes(("attempt/" + id).getBytes(StandardCharsets.UTF_8));
  }
}

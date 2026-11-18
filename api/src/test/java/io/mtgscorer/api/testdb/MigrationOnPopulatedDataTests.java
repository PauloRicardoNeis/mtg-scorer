package io.mtgscorer.api.testdb;

import static org.assertj.core.api.Assertions.assertThat;

import io.mtgscorer.api.testdata.Dataset;
import io.mtgscorer.api.testdata.DatasetScale;
import io.mtgscorer.api.testdata.DatasetScale.FormatProfile;
import io.mtgscorer.api.testdata.GeneratedRun;
import io.mtgscorer.api.testdata.ScoreRunGenerator;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every migration after the catalog's first three, applied one at a time to a database that already
 * holds published rows of every earlier shape: the catalog at V3, then before each step a new run
 * per format as that version's file would carry it (v1 files before V5, the Overall run from V7,
 * prices from V6). Each step must keep every existing row's existing columns exactly, keep every
 * published view exposing all of its table's columns, and leave publication working. A new
 * migration joins the staircase by being in {@code db/migration}; the generator must then write any
 * column it adds that has no default.
 */
@Tag("postgres")
class MigrationOnPopulatedDataTests {
  /** The last version applied before the staircase starts: the catalog schema. */
  static final String BASE = "3";

  private final TestPostgres postgres = TestPostgres.fromEnvironment();

  @Test
  void eachMigrationKeepsPublishedRowsAndPublishingWorks() throws SQLException {
    DatasetScale scale = DatasetScale.configured();
    Dataset dataset = Dataset.generate(scale, Dataset.DEFAULT_SEED);
    String database = postgres.createDatabase("mtg_migrate_" + scale.name());
    GeneratedDatabase.migrate(postgres, database, BASE);
    List<String> steps = new ArrayList<>();
    for (MigrationInfo info : flyway(database).info().pending())
      steps.add(info.getVersion().getVersion());
    assertThat(steps).as("migrations after V" + BASE).isNotEmpty();
    int published = 0;
    boolean pricesPublished = false;
    try (Connection admin = postgres.connect(database)) {
      DatasetPublisher publisher = new DatasetPublisher(admin);
      publisher.publishCatalog(dataset.catalog());
      for (int step = 0; step < steps.size(); step++) {
        String version = steps.get(step);
        Map<String, Fingerprint> before = fingerprints(admin);
        GeneratedDatabase.migrate(postgres, database, version);
        Map<String, Fingerprint> after = fingerprints(admin, before);
        for (var table : before.entrySet())
          assertThat(after.get(table.getKey()))
              .as("rows of %s after V%s", table.getKey(), version)
              .isEqualTo(table.getValue());
        assertViewsExposeTheirTables(admin, version);

        int schema = publisher.schemaVersion();
        List<GeneratedRun> runs = new ArrayList<>();
        for (FormatProfile profile : scale.formats()) {
          // A distinct seed per step: a new run on the same catalog, never a republication.
          GeneratedRun run =
              ScoreRunGenerator.generate(
                  dataset.catalog(),
                  profile,
                  dataset.latestWindow(),
                  dataset.windows(),
                  Dataset.DEFAULT_SEED + 1 + step);
          publisher.publishRun(run, schema < 5 ? "score-run-file-v1" : run.schemaVersion());
          runs.add(run);
          published++;
        }
        if (schema >= 7) {
          publisher.publishRun(
              ScoreRunGenerator.overall(
                  runs, scale.formats(), dataset.latestWindow(), Dataset.DEFAULT_SEED + 1 + step));
          published++;
        }
        if (schema >= 6 && !pricesPublished) {
          publisher.publishPrices(dataset.prices());
          pricesPublished = true;
        }
      }
      assertThat(count(admin, "SELECT count(*) FROM scores.score_run WHERE state='published'"))
          .isEqualTo(published);
    }
    // The reader sees every published row through the views, as the API does.
    postgres.grantReader(database);
    try (Connection reader = readerConnection(database)) {
      assertThat(count(reader, "SELECT count(*) FROM scores.published_score_run"))
          .isEqualTo(published);
      for (String view : views(reader))
        assertThat(count(reader, "SELECT count(*) FROM " + view)).as(view).isNotNegative();
      assertThat(count(reader, "SELECT count(*) FROM catalog.published_catalog_card"))
          .isEqualTo(dataset.catalog().cards().size());
    }
  }

  private Flyway flyway(String database) {
    return Flyway.configure()
        .dataSource(postgres.url(database), postgres.user(), postgres.password())
        .locations("classpath:db/migration")
        .load();
  }

  private Connection readerConnection(String database) throws SQLException {
    return java.sql.DriverManager.getConnection(
        postgres.url(database), TestPostgres.READER, TestPostgres.READER_PASSWORD);
  }

  /** A table's row count and an order-independent digest of its rows over the given columns. */
  record Fingerprint(List<String> columns, long rows, String digest) {}

  private static Map<String, Fingerprint> fingerprints(Connection connection) throws SQLException {
    return fingerprints(connection, null);
  }

  /** Every table's fingerprint; with {@code earlier}, over the columns each table had then. */
  private static Map<String, Fingerprint> fingerprints(
      Connection connection, Map<String, Fingerprint> earlier) throws SQLException {
    Map<String, List<String>> tables = new TreeMap<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "SELECT c.table_schema||'.'||c.table_name, c.column_name"
                    + " FROM information_schema.columns c JOIN information_schema.tables t"
                    + " USING(table_schema,table_name)"
                    + " WHERE c.table_schema IN ('catalog','scores','prices')"
                    + " AND t.table_type='BASE TABLE' ORDER BY 1, c.ordinal_position")) {
      while (rows.next())
        tables.computeIfAbsent(rows.getString(1), key -> new ArrayList<>()).add(rows.getString(2));
    }
    Map<String, Fingerprint> result = new LinkedHashMap<>();
    for (var table : tables.entrySet()) {
      List<String> columns =
          earlier == null
              ? table.getValue()
              : earlier.containsKey(table.getKey()) ? earlier.get(table.getKey()).columns() : null;
      if (columns == null) continue;
      String row =
          "md5(ROW("
              + columns.stream().map(c -> '"' + c + '"').collect(Collectors.joining(","))
              + ")::text)";
      try (Statement statement = connection.createStatement();
          ResultSet digest =
              statement.executeQuery(
                  "SELECT count(*), coalesce(md5(string_agg(h, '' ORDER BY h)), '')"
                      + " FROM (SELECT "
                      + row
                      + " h FROM "
                      + table.getKey()
                      + ") rows")) {
        digest.next();
        result.put(
            table.getKey(), new Fingerprint(columns, digest.getLong(1), digest.getString(2)));
      }
    }
    return result;
  }

  /** Every published_* view lists every column of the table it publishes. */
  private static void assertViewsExposeTheirTables(Connection connection, String version)
      throws SQLException {
    Map<String, Set<String>> columns = new TreeMap<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "SELECT table_schema||'.'||table_name, column_name FROM information_schema.columns"
                    + " WHERE table_schema IN ('catalog','scores','prices')")) {
      while (rows.next())
        columns
            .computeIfAbsent(rows.getString(1), key -> new java.util.HashSet<>())
            .add(rows.getString(2));
    }
    for (String view : views(connection)) {
      String schema = view.substring(0, view.indexOf('.'));
      String suffix = view.substring(view.indexOf(".published_") + ".published_".length());
      String table =
          columns.containsKey(schema + "." + suffix)
              ? schema + "." + suffix
              : schema + ".catalog_" + suffix;
      assertThat(columns).as("table published by " + view).containsKey(table);
      assertThat(columns.get(view))
          .as("columns of %s after V%s", view, version)
          .containsAll(columns.get(table));
    }
  }

  private static List<String> views(Connection connection) throws SQLException {
    List<String> views = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "SELECT table_schema||'.'||table_name FROM information_schema.views"
                    + " WHERE table_schema IN ('catalog','scores','prices')"
                    + " AND table_name LIKE 'published\\_%' ORDER BY 1")) {
      while (rows.next()) views.add(rows.getString(1));
    }
    return views;
  }

  private static long count(Connection connection, String sql) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet row = statement.executeQuery()) {
      row.next();
      return row.getLong(1);
    }
  }
}

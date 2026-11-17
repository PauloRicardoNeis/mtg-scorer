package io.mtgscorer.api.testdb;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The PostgreSQL server the database tests run against, reached as an administrator: the local
 * cluster on 55432 by default, the CI service when {@code MTG_TEST_PG_URL} names it. Each test
 * database is created fresh and dropped when the JVM exits, unless {@code -Dmtg.test.pg.keep=true}
 * asks to keep it for inspection.
 */
public final class TestPostgres {
  /** The login the API's repositories run as: reader roles only, like the deployed API. */
  public static final String READER = "mtg_test_reader";

  public static final String READER_PASSWORD = "local-test-only";

  private final String url;
  private final String user;
  private final String password;

  private TestPostgres(String url, String user, String password) {
    this.url = url;
    this.user = user;
    this.password = password;
  }

  public static TestPostgres fromEnvironment() {
    return new TestPostgres(
        setting("mtg.test.pg.url", "MTG_TEST_PG_URL", "jdbc:postgresql://127.0.0.1:55432/postgres"),
        setting("mtg.test.pg.user", "MTG_TEST_PG_USER", "postgres"),
        setting("mtg.test.pg.password", "MTG_TEST_PG_PASSWORD", ""));
  }

  private static String setting(String property, String variable, String fallback) {
    String value = System.getProperty(property, System.getenv(variable));
    return value == null ? fallback : value;
  }

  public String user() {
    return user;
  }

  public String password() {
    return password;
  }

  /** The JDBC URL of another database on the same server. */
  public String url(String database) {
    return url.replaceFirst("^(jdbc:postgresql://[^/]+/)[^?]*", "$1" + database);
  }

  public Connection connect(String database) throws SQLException {
    Properties properties = new Properties();
    properties.setProperty("user", user);
    properties.setProperty("password", password);
    try {
      return DriverManager.getConnection(url(database), properties);
    } catch (SQLException unreachable) {
      throw new SQLException(
          "PostgreSQL is not reachable at "
              + url(database)
              + ". The postgres-tagged tests need a server: start the local one (scripts/demo.py up"
              + " starts it on 55432) or set MTG_TEST_PG_URL, MTG_TEST_PG_USER and"
              + " MTG_TEST_PG_PASSWORD.",
          unreachable);
    }
  }

  /** A new, empty database named {@code prefix_<random>}. */
  public String createDatabase(String prefix) throws SQLException {
    String name = prefix + "_" + HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
    try (Connection admin = connect(database());
        Statement statement = admin.createStatement()) {
      statement.execute("CREATE DATABASE " + name + " ENCODING 'UTF8' TEMPLATE template0");
    }
    if (!Boolean.getBoolean("mtg.test.pg.keep"))
      Runtime.getRuntime().addShutdownHook(new Thread(() -> drop(name)));
    else System.out.println("Keeping test database " + name + " (" + url(name) + ")");
    return name;
  }

  public void drop(String name) {
    try (Connection admin = connect(database());
        Statement statement = admin.createStatement()) {
      statement.execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
    } catch (SQLException ignored) {
      // The server may already be gone at JVM exit; the next run creates its own database.
    }
  }

  /** The reader login, granted what the API's role is granted once migrations created the roles. */
  public void grantReader(String database) throws SQLException {
    try (Connection admin = connect(database);
        Statement statement = admin.createStatement()) {
      statement.execute(
          "DO $$ BEGIN IF NOT EXISTS(SELECT FROM pg_roles WHERE rolname='"
              + READER
              + "') THEN CREATE ROLE "
              + READER
              + " LOGIN PASSWORD '"
              + READER_PASSWORD
              + "'; END IF; END $$");
      // Roles a migration has not created yet (on an older schema) are skipped.
      statement.execute(
          "DO $$ DECLARE r text; BEGIN FOREACH r IN ARRAY"
              + " ARRAY['catalog_reader','catalog_import_admin','score_reader','price_reader'] LOOP"
              + " IF EXISTS(SELECT FROM pg_roles WHERE rolname=r) THEN"
              + " EXECUTE format('GRANT %I TO "
              + READER
              + "', r); END IF; END LOOP; END $$");
    }
  }

  private String database() {
    return url.replaceFirst("^jdbc:postgresql://[^/]+/([^?]*).*$", "$1");
  }
}

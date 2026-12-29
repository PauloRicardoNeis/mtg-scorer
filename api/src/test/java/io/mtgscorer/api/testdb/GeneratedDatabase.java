package io.mtgscorer.api.testdb;

import io.mtgscorer.api.testdata.Dataset;
import io.mtgscorer.api.testdata.DatasetScale;
import io.mtgscorer.api.testdata.GeneratedRun;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * One database per test JVM, migrated to the latest version and loaded with the generated dataset
 * at the configured scale ({@code -Dmtg.dataset.scale}): every window of every format, the Overall
 * runs, prices, then planner statistics. Spring test contexts point their reader data source and
 * Flyway at it through {@link Initializer}; Flyway then finds nothing to migrate and validates.
 */
public final class GeneratedDatabase {
  private static GeneratedDatabase instance;

  private final TestPostgres postgres;
  private final String name;
  private final Dataset dataset;
  private final Duration loadTime;

  private GeneratedDatabase(DatasetScale scale) throws SQLException {
    long started = System.nanoTime();
    postgres = TestPostgres.fromEnvironment();
    dataset = Dataset.generate(scale, Dataset.DEFAULT_SEED);
    name = postgres.createDatabase("mtg_jdbc_" + scale.name());
    migrate(postgres, name, null);
    postgres.grantReader(name);
    try (Connection admin = postgres.connect(name)) {
      DatasetPublisher publisher = new DatasetPublisher(admin);
      long phase = System.nanoTime();
      publisher.publishCatalog(dataset.catalog());
      phase = report("catalog", phase);
      for (int window = 0; window < dataset.windows(); window++) {
        List<GeneratedRun> runs = dataset.window(window);
        phase = report("generate window " + window, phase);
        for (GeneratedRun run : runs) publisher.publishRun(run);
        phase = report("publish window " + window, phase);
      }
      publisher.publishPrices(dataset.prices());
      publisher.analyze();
      report("prices and statistics", phase);
    }
    loadTime = Duration.ofNanos(System.nanoTime() - started);
    System.out.printf(
        "Generated %s dataset in %s: %d cards, %d printings, %d windows of %d formats%n",
        scale.name(),
        name,
        dataset.catalog().cards().size(),
        dataset.catalog().printingCount(),
        dataset.windows(),
        scale.formats().size() + 1);
  }

  /** Prints how long a loading phase took and returns the time the next one starts. */
  private static long report(String phase, long started) {
    long now = System.nanoTime();
    System.out.printf("  %-24s %6d ms%n", phase, (now - started) / 1_000_000);
    return now;
  }

  public static synchronized GeneratedDatabase get() {
    if (instance == null) {
      try {
        instance = new GeneratedDatabase(DatasetScale.configured());
      } catch (SQLException failure) {
        throw new IllegalStateException("Could not build the generated test database", failure);
      }
    }
    return instance;
  }

  /** Applies the migrations up to {@code target} (a version such as "7"), or all when null. */
  static void migrate(TestPostgres postgres, String database, String target) {
    var configuration =
        Flyway.configure()
            .dataSource(postgres.url(database), postgres.user(), postgres.password())
            .locations("classpath:db/migration");
    if (target != null) configuration.target(target);
    configuration.load().migrate();
  }

  public Dataset dataset() {
    return dataset;
  }

  public TestPostgres postgres() {
    return postgres;
  }

  public String name() {
    return name;
  }

  public Duration loadTime() {
    return loadTime;
  }

  /** Points a test context's data source (as the reader) and Flyway (as the owner) here. */
  public static final class Initializer
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      GeneratedDatabase database = get();
      String url = database.postgres.url(database.name);
      context
          .getEnvironment()
          .getPropertySources()
          .addFirst(
              new MapPropertySource(
                  "generatedDatabase",
                  Map.of(
                      "spring.datasource.url",
                      url,
                      "spring.datasource.username",
                      TestPostgres.READER,
                      "spring.datasource.password",
                      TestPostgres.READER_PASSWORD,
                      "spring.flyway.enabled",
                      "true",
                      "spring.flyway.url",
                      url,
                      "spring.flyway.user",
                      database.postgres.user(),
                      "spring.flyway.password",
                      database.postgres.password())));
    }
  }
}

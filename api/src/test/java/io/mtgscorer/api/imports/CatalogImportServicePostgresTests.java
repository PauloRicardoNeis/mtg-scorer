package io.mtgscorer.api.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.mtgscorer.api.error.CatalogProblem;
import io.mtgscorer.api.testdb.PostgresTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Import requests through V2's functions, as the API's role: one job is active at a time and its
 * status reads back. Each test's transaction is rolled back, so no job outlives it.
 */
@PostgresTest
class CatalogImportServicePostgresTests {
  @Autowired private CatalogImportService imports;

  @Test
  void aSecondRequestReturnsTheJobAlreadyQueued() {
    var first = imports.request();
    assertThat(first.state()).isEqualTo("queued");
    assertThat(first.status_url()).endsWith(first.job_id().toString());
    assertThat(imports.request().job_id()).isEqualTo(first.job_id());
    assertThat(imports.status(first.job_id()).state()).isEqualTo("queued");
  }

  @Test
  void anUnknownJobIsNotFound() {
    assertThatThrownBy(() -> imports.status(UUID.randomUUID()))
        .isInstanceOfSatisfying(
            CatalogProblem.class,
            problem -> assertThat(problem.code()).isEqualTo("import_not_found"));
  }
}

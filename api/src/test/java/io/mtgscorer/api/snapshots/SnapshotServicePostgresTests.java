package io.mtgscorer.api.snapshots;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.mtgscorer.api.error.CatalogProblem;
import io.mtgscorer.api.testdata.GeneratedCatalog;
import io.mtgscorer.api.testdb.GeneratedDatabase;
import io.mtgscorer.api.testdb.PostgresTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Snapshot resolution and description over the generated catalog, as the reader role. */
@PostgresTest
class SnapshotServicePostgresTests {
  @Autowired private SnapshotService snapshots;

  private final GeneratedCatalog catalog = GeneratedDatabase.get().dataset().catalog();

  @Test
  void resolvesTheActiveSnapshotAndRejectsAnUnknownOne() {
    assertThat(snapshots.resolve(null)).isEqualTo(catalog.snapshotId());
    assertThat(snapshots.resolve(catalog.snapshotId())).isEqualTo(catalog.snapshotId());
    assertThatThrownBy(() -> snapshots.resolve("catalog-" + "0".repeat(64)))
        .isInstanceOfSatisfying(
            CatalogProblem.class,
            problem -> assertThat(problem.code()).isEqualTo("snapshot_not_found"));
  }

  @Test
  void describesTheSnapshotWithItsCountsAndEverySet() {
    var detail = snapshots.detail(null);
    assertThat(detail.catalog_snapshot_id()).isEqualTo(catalog.snapshotId());
    assertThat(detail.card_count()).isEqualTo(catalog.cards().size());
    assertThat(detail.printing_count()).isEqualTo(catalog.printingCount());
    assertThat(detail.sets()).hasSize(catalog.setCodes().size());
    assertThat(snapshots.list().items())
        .singleElement()
        .satisfies(item -> assertThat(item.catalog_snapshot_id()).isEqualTo(catalog.snapshotId()));
  }
}

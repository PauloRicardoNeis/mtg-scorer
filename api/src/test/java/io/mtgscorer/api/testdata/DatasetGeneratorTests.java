package io.mtgscorer.api.testdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The generator without a database: the same seed gives the same rows, a different seed different
 * ones, and the shapes the PostgreSQL suites rely on are present. Runs in the default build.
 */
class DatasetGeneratorTests {
  private static String digest(Dataset dataset) {
    StringBuilder text = new StringBuilder();
    for (RowSet rows : dataset.catalog().rowSets())
      for (Object[] row : rows.rows()) text.append(Arrays.deepToString(row)).append('\n');
    for (GeneratedRun run : dataset.window(dataset.latestWindow()))
      for (RowSet rows : run.rowSets())
        for (Object[] row : rows.rows()) text.append(Arrays.deepToString(row)).append('\n');
    return Ids.sha256(text.toString());
  }

  @Test
  void theSameSeedGeneratesTheSameRows() {
    assertThat(digest(Dataset.generate(DatasetScale.SMALL, 7)))
        .isEqualTo(digest(Dataset.generate(DatasetScale.SMALL, 7)))
        .isNotEqualTo(digest(Dataset.generate(DatasetScale.SMALL, 8)));
  }

  @Test
  void theCatalogHasTheShapesTheSqlMustHandle() {
    GeneratedCatalog catalog = Dataset.generate(DatasetScale.SMALL, Dataset.DEFAULT_SEED).catalog();
    assertThat(catalog.cards()).hasSize(DatasetScale.SMALL.cards());
    assertThat(catalog.cards()).anyMatch(card -> card.name().contains(" // "));
    assertThat(catalog.cards()).anyMatch(card -> !card.name().chars().allMatch(c -> c < 128));
    assertThat(catalog.cards())
        .anyMatch(card -> card.typeLine() == null && card.faces().size() == 2);
    assertThat(catalog.cards()).anyMatch(card -> card.colors() == null);
    Set<String> keys = new HashSet<>();
    assertThat(catalog.cards()).as("shared name keys").anyMatch(card -> !keys.add(card.nameKey()));
    assertThat(catalog.setCodes()).anyMatch(code -> code.startsWith("p"));
    assertThat(catalog.cards().getFirst().printings()).hasSize(DatasetScale.SMALL.maxPrintings());
  }

  @Test
  void runsCountWhatTheirDecksPlay() {
    Dataset dataset = Dataset.generate(DatasetScale.SMALL, Dataset.DEFAULT_SEED);
    List<GeneratedRun> latest = dataset.window(dataset.latestWindow());
    for (GeneratedRun run : latest) {
      if (run.overall()) {
        assertThat(run.decks()).isEmpty();
        continue;
      }
      long listed = run.decks().stream().mapToLong(deck -> deck.mainboard().length).sum();
      long counted = 0;
      for (int c = 0; c < run.cardCount(); c++) {
        counted += run.deckCount(c);
        assertThat(run.deckPositions(c)).hasSize(run.deckCount(c)).isSorted();
      }
      assertThat(listed).as(run.formatName()).isEqualTo(counted);
    }
    assertThat(dataset.window(0).getFirst().decks()).as("earlier windows list no decks").isEmpty();
  }
}

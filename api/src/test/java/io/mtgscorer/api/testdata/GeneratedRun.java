package io.mtgscorer.api.testdata;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.IntFunction;
import tools.jackson.databind.json.JsonMapper;

/**
 * One generated score run, as a score-run file would publish it: its cards with what their decks
 * add up to, each method's scores and inputs, its archetypes and, for the latest window, its decks
 * with their lists. Per-card values live in column arrays indexed by the card's position in the
 * run, so the EDH run's eight million deck positions stay a few dozen megabytes.
 */
public final class GeneratedRun {
  public record Method(
      String id,
      String version,
      String label,
      String description,
      List<String> outputs,
      List<String> inputs) {}

  public record Deck(
      int position,
      String sourceDeckId,
      String eventId,
      String eventName,
      String eventUrl,
      LocalDate occurredOn,
      Integer players,
      String archetype,
      Integer finalRank,
      Boolean madeTopCut,
      Integer wins,
      Integer losses,
      Integer draws,
      int[] mainboard,
      short[] mainboardCopies,
      int[] commanders,
      UUID[] sideboard,
      String[] sideboardNames,
      short[] sideboardCopies) {}

  public record Archetype(
      String label,
      int deckCount,
      UUID[] coreCards,
      UUID[] commanders,
      int eventCount,
      Integer topCutCount,
      int topCutKnownDecks,
      int recordDecks,
      int wins,
      int losses,
      int draws,
      Double winRate,
      Double winRateDelta,
      Double winRateCi95,
      Double topCutLift,
      double shareDelta,
      int[] seriesDecks) {}

  public record CardArchetype(int card, int position, String label, int deckCount) {}

  // Run identity.
  String scoreRunId;
  String schemaVersion;
  String formatName;
  LocalDate startsOn;
  LocalDate endsBefore;
  int playersPerGame;
  boolean overall;
  List<Method> methods;
  Map<String, Object> summary;

  // Cards, one entry per card of the run.
  UUID[] oracle;
  String[] name;
  boolean[] scored;
  int[] deckCount;
  int[] eventCount;
  Integer[] topCutCount;
  int[] topCutKnown;
  String[] archetypeLabel;
  int[] archetypeDeckCount;
  int[] labelledDeckCount;
  Integer[] mainboardCopies;
  Integer[] recordDecks;
  Integer[] recordWins;
  Integer[] recordLosses;
  Integer[] recordDraws;
  Double[] winRate;
  Double[] winRateDelta;
  Double[] winRateCi95;
  Double[] topCutLift;
  Double[] shareDelta;
  int[][] series;
  Integer[] archetypeCount;
  int[][] deckPositions;
  short[][] deckCopies;
  List<CardArchetype> cardArchetypes = List.of();

  /** scores[method][output][card]; NaN is a card the method could not score. */
  double[][][] scores;

  /** inputs[method][input][card]; NaN is a missing input. */
  double[][][] inputs;

  List<Archetype> archetypes = List.of();
  List<Deck> decks = List.of();

  GeneratedRun() {}

  public String scoreRunId() {
    return scoreRunId;
  }

  public String formatName() {
    return formatName;
  }

  public LocalDate windowEndsBefore() {
    return endsBefore;
  }

  public boolean overall() {
    return overall;
  }

  public int cardCount() {
    return oracle.length;
  }

  public UUID oracleId(int card) {
    return oracle[card];
  }

  public String name(int card) {
    return name[card];
  }

  public boolean scored(int card) {
    return scored[card];
  }

  public int deckCount(int card) {
    return deckCount[card];
  }

  public int[] deckPositions(int card) {
    return deckPositions == null ? null : deckPositions[card];
  }

  public short[] deckCopies(int card) {
    return deckCopies == null ? null : deckCopies[card];
  }

  public List<Method> methods() {
    return methods;
  }

  public List<Deck> decks() {
    return decks;
  }

  public List<Archetype> archetypes() {
    return archetypes;
  }

  /** The stored value of a method's output for a scored card; null when unscored or missing. */
  public Double score(String method, String output, int card) {
    for (int m = 0; m < methods.size(); m++) {
      if (!methods.get(m).id().equals(method)) continue;
      int o = methods.get(m).outputs().indexOf(output);
      if (o < 0 || !scored[card]) return null;
      double value = scores[m][o][card];
      return Double.isNaN(value) ? null : value;
    }
    return null;
  }

  /** The {@code begin_score_publication} header, with the row counts the publisher loaded. */
  public String header(JsonMapper json, String schema, Map<String, Long> rowCounts) {
    Map<String, Object> header = new LinkedHashMap<>();
    header.put("score_run_id", scoreRunId);
    header.put("schema_version", schema);
    header.put("source", "topdeck");
    header.put("format_name", formatName);
    header.put("window_starts_on", startsOn.toString());
    header.put("window_ends_before", endsBefore.toString());
    header.put("dataset_snapshot_id", "topdeck-history-generated");
    header.put("parser_version", "topdeck-bulk-v5");
    header.put("feature_pipeline_version", "card-usage-v8");
    header.put("cohort_rules_hash", Ids.sha256(scoreRunId + "/rules"));
    header.put("population_rule", "mainboard-cards-without-basic-lands-v1");
    header.put("attribution", "Tournament data from TopDeck.gg (generated)");
    header.put("summary", summary);
    header.put("row_counts", rowCounts);
    header.put("results_sha256", Ids.sha256(scoreRunId + "/results"));
    return json.writeValueAsString(header);
  }

  /** The schema version this run's file has. */
  public String schemaVersion() {
    return schemaVersion;
  }

  public List<RowSet> rowSets() {
    String run = scoreRunId;
    List<RowSet> sets = new ArrayList<>();
    sets.add(
        new RowSet(
            "scores.score_run_card",
            "cards",
            List.of(
                "score_run_id",
                "oracle_id",
                "name",
                "scored",
                "deck_count",
                "event_count",
                "top_cut_count",
                "top_cut_known_decks",
                "archetype_label",
                "archetype_deck_count",
                "labelled_deck_count",
                "mainboard_copies",
                "record_decks",
                "record_wins",
                "record_losses",
                "record_draws",
                "win_rate",
                "win_rate_delta",
                "win_rate_ci95",
                "top_cut_lift",
                "share_delta",
                "series_decks",
                "archetype_count",
                "deck_positions",
                "deck_copies"),
            () ->
                indexed(
                    oracle.length,
                    c ->
                        new Object[] {
                          run,
                          oracle[c],
                          name[c],
                          scored[c],
                          deckCount[c],
                          eventCount[c],
                          topCutCount[c],
                          topCutKnown[c],
                          archetypeLabel[c],
                          archetypeDeckCount[c],
                          labelledDeckCount[c],
                          at(mainboardCopies, c),
                          at(recordDecks, c),
                          at(recordWins, c),
                          at(recordLosses, c),
                          at(recordDraws, c),
                          at(winRate, c),
                          at(winRateDelta, c),
                          at(winRateCi95, c),
                          at(topCutLift, c),
                          at(shareDelta, c),
                          series == null ? null : series[c],
                          at(archetypeCount, c),
                          deckPositions == null ? null : deckPositions[c],
                          deckCopies == null ? null : deckCopies[c]
                        })));
    sets.add(
        new RowSet(
            "scores.score_run_method",
            "methods",
            List.of(
                "score_run_id",
                "method_id",
                "method_version",
                "method_config_hash",
                "label",
                "description",
                "outputs"),
            () ->
                methods.stream()
                    .map(
                        m ->
                            new Object[] {
                              run,
                              m.id(),
                              m.version(),
                              Ids.sha256(m.version()),
                              m.label(),
                              m.description(),
                              m.outputs().toArray(String[]::new)
                            })
                    .iterator()));
    sets.add(
        new RowSet(
            "scores.card_score",
            "scores",
            List.of("score_run_id", "method_id", "oracle_id", "output", "value"),
            () -> values(run, scores, true)));
    sets.add(
        new RowSet(
            "scores.card_score_input",
            "inputs",
            List.of("score_run_id", "method_id", "oracle_id", "input_name", "value"),
            () -> values(run, inputs, false)));
    sets.add(
        new RowSet(
            "scores.score_run_card_archetype",
            "card_archetypes",
            List.of("score_run_id", "oracle_id", "position", "label", "deck_count"),
            () ->
                cardArchetypes.stream()
                    .map(
                        a ->
                            new Object[] {
                              run, oracle[a.card()], (short) a.position(), a.label(), a.deckCount()
                            })
                    .iterator()));
    sets.add(
        new RowSet(
            "scores.score_run_archetype",
            "archetypes",
            List.of(
                "score_run_id",
                "label",
                "deck_count",
                "core_cards",
                "commanders",
                "event_count",
                "top_cut_count",
                "top_cut_known_decks",
                "record_decks",
                "record_wins",
                "record_losses",
                "record_draws",
                "win_rate",
                "win_rate_delta",
                "win_rate_ci95",
                "top_cut_lift",
                "share_delta",
                "series_decks"),
            () ->
                archetypes.stream()
                    .map(
                        a ->
                            new Object[] {
                              run,
                              a.label(),
                              a.deckCount(),
                              a.coreCards(),
                              a.commanders(),
                              a.eventCount(),
                              a.topCutCount(),
                              a.topCutKnownDecks(),
                              a.recordDecks(),
                              a.wins(),
                              a.losses(),
                              a.draws(),
                              a.winRate(),
                              a.winRateDelta(),
                              a.winRateCi95(),
                              a.topCutLift(),
                              a.shareDelta(),
                              a.seriesDecks()
                            })
                    .iterator()));
    sets.add(
        new RowSet(
            "scores.score_run_deck",
            "decks",
            List.of(
                "score_run_id",
                "position",
                "source_deck_id",
                "source_event_id",
                "event_name",
                "event_url",
                "occurred_on",
                "players",
                "archetype_label",
                "final_rank",
                "made_top_cut",
                "record_wins",
                "record_losses",
                "record_draws",
                "mainboard",
                "mainboard_copies",
                "commanders",
                "sideboard",
                "sideboard_names",
                "sideboard_copies"),
            () ->
                decks.stream()
                    .map(
                        d ->
                            new Object[] {
                              run,
                              d.position(),
                              d.sourceDeckId(),
                              d.eventId(),
                              d.eventName(),
                              d.eventUrl(),
                              d.occurredOn(),
                              d.players(),
                              d.archetype(),
                              d.finalRank(),
                              d.madeTopCut(),
                              d.wins(),
                              d.losses(),
                              d.draws(),
                              uuids(d.mainboard()),
                              d.mainboardCopies(),
                              uuids(d.commanders()),
                              d.sideboard(),
                              d.sideboardNames(),
                              d.sideboardCopies()
                            })
                    .iterator()));
    return sets;
  }

  private UUID[] uuids(int[] cards) {
    UUID[] ids = new UUID[cards.length];
    for (int i = 0; i < cards.length; i++) ids[i] = oracle[cards[i]];
    return ids;
  }

  private static <T> T at(T[] values, int index) {
    return values == null ? null : values[index];
  }

  private static Iterator<Object[]> indexed(int size, IntFunction<Object[]> row) {
    return new Iterator<>() {
      int next;

      @Override
      public boolean hasNext() {
        return next < size;
      }

      @Override
      public Object[] next() {
        if (next >= size) throw new NoSuchElementException();
        return row.apply(next++);
      }
    };
  }

  /** Every (method, output or input, scored card) value, method by method. */
  private Iterator<Object[]> values(String run, double[][][] values, boolean outputs) {
    List<int[]> slots = new ArrayList<>();
    for (int m = 0; m < methods.size(); m++) {
      List<String> names = outputs ? methods.get(m).outputs() : methods.get(m).inputs();
      for (int o = 0; o < names.size(); o++) slots.add(new int[] {m, o});
    }
    int cards = oracle.length;
    return new Iterator<>() {
      int slot;
      int card = nextScored(0);

      private int nextScored(int from) {
        while (from < cards && !scored[from]) from++;
        return from;
      }

      @Override
      public boolean hasNext() {
        while (slot < slots.size() && card >= cards) {
          slot++;
          card = nextScored(0);
        }
        return slot < slots.size();
      }

      @Override
      public Object[] next() {
        if (!hasNext()) throw new NoSuchElementException();
        int m = slots.get(slot)[0];
        int o = slots.get(slot)[1];
        Method method = methods.get(m);
        double value = values[m][o][card];
        Object[] row = {
          run,
          method.id(),
          oracle[card],
          (outputs ? method.outputs() : method.inputs()).get(o),
          Double.isNaN(value) ? null : value
        };
        card = nextScored(card + 1);
        return row;
      }
    };
  }
}

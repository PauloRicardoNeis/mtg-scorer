package io.mtgscorer.api.testdata;

import io.mtgscorer.api.testdata.DatasetScale.FormatProfile;
import io.mtgscorer.api.testdata.GeneratedCatalog.Card;
import io.mtgscorer.api.testdata.GeneratedRun.Archetype;
import io.mtgscorer.api.testdata.GeneratedRun.CardArchetype;
import io.mtgscorer.api.testdata.GeneratedRun.Deck;
import io.mtgscorer.api.testdata.GeneratedRun.Method;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Score runs shaped like TopDeck cohorts. Decks are drawn first, from a heavy-tailed popularity
 * curve over the format's card pool and, when labelled, from their archetype's core; everything a
 * card or an archetype states is then counted from those decks, so every CHECK of V4 to V10 and
 * every promotion invariant holds by construction rather than by tuning.
 */
public final class ScoreRunGenerator {
  private ScoreRunGenerator() {}

  /** The latest window ends here; earlier windows end a month apart before it. */
  static final LocalDate LATEST_END = LocalDate.of(2026, 10, 1);

  static final int SERIES = 12;
  static final int PERIOD_DAYS = 30;

  /** The five methods of a card-usage-v8 format run, with production's outputs and inputs. */
  static final List<Method> FORMAT_METHODS =
      List.of(
          new Method(
              "constructed-score",
              "constructed-score-v1",
              "Constructed score",
              "How much winning decks lean on the card.",
              List.of("score"),
              List.of("deck_share", "top_cut_lift", "win_rate_delta", "evidence")),
          new Method(
              "foundation",
              "foundation-v2",
              "Staple, Build-around and Evidence",
              "Breadth against depth of play.",
              List.of(
                  "staple",
                  "buildaround_signal",
                  "evidence",
                  "distinctiveness_delta",
                  "staple_feature_coverage",
                  "buildaround_feature_coverage"),
              List.of()),
          new Method(
              "hidden-gem-score",
              "hidden-gem-score-v1",
              "Hidden gem score",
              "Strong results from few decks.",
              List.of("score"),
              List.of(
                  "deck_share",
                  "playset_share",
                  "win_rate_delta",
                  "top_cut_lift",
                  "evidence",
                  "price_rank",
                  "novelty")),
          new Method(
              "max-ratio",
              "max-ratio-v1",
              "Relative volume",
              "Decks against the most played card.",
              List.of("max_ratio"),
              List.of("deck_count", "max_deck_count")),
          new Method(
              "signature-score",
              "signature-score-v1",
              "Signature score",
              "How much the card defines its archetypes.",
              List.of("score"),
              List.of("archetype_share", "lift", "deck_share", "evidence", "spread", "focus")));

  static final Method OVERALL_METHOD =
      new Method(
          "overall-grade",
          "overall-grade-v1",
          "Overall grade",
          "Each format's constructed score, weighted by its decks.",
          List.of("score"),
          List.of("blend", "evidence", "formats"));

  private static final String[] GUILDS = {
    "Azorius",
    "Dimir",
    "Rakdos",
    "Gruul",
    "Selesnya",
    "Orzhov",
    "Izzet",
    "Golgari",
    "Boros",
    "Simic",
    "Mono-White",
    "Mono-Blue",
    "Mono-Black",
    "Mono-Red",
    "Mono-Green",
    "Jeskai",
    "Sultai",
    "Mardu",
    "Temur",
    "Abzan",
    "Esper",
    "Grixis",
    "Jund",
    "Naya",
    "Bant",
    "Colorless",
    "Domain"
  };
  private static final String[] PLANS = {
    "Aggro",
    "Control",
    "Midrange",
    "Tempo",
    "Combo",
    "Ramp",
    "Prowess",
    "Tron",
    "Storm",
    "Reanimator",
    "Affinity",
    "Burn",
    "Delver",
    "Elves",
    "Merfolk",
    "Death & Taxes",
    "Lands",
    "Scam",
    "Murktide",
    "Energy",
    "Dredge",
    "Belcher",
    "Painter",
    "Doomsday",
    "Shadow"
  };

  /** The format's run for one window; window {@code windows - 1} is the latest and lists decks. */
  public static GeneratedRun generate(
      GeneratedCatalog catalog, FormatProfile profile, int window, int windows, long seed) {
    return new Builder(catalog, profile, window, windows, seed).build();
  }

  /** The Overall run combining one window's format runs, as score-overall would publish it. */
  public static GeneratedRun overall(
      List<GeneratedRun> formats, List<FormatProfile> profiles, int window, long seed) {
    Map<UUID, Integer> index = new LinkedHashMap<>();
    List<String> names = new ArrayList<>();
    List<int[]> totals = new ArrayList<>(); // deck_count, event_count, scored formats
    List<double[]> blend = new ArrayList<>(); // weighted score sum, weight sum
    int totalDecks = 0;
    List<Map<String, Object>> components = new ArrayList<>();
    LocalDate start = null;
    LocalDate end = null;
    for (int f = 0; f < formats.size(); f++) {
      GeneratedRun run = formats.get(f);
      int decks = profiles.get(f).decks();
      totalDecks += decks;
      double weight = Math.round(Math.log1p(decks) / Math.log1p(100_000) * 10_000) / 10_000.0;
      start = start == null || run.startsOn.isBefore(start) ? run.startsOn : start;
      end = end == null || run.endsBefore.isAfter(end) ? run.endsBefore : end;
      int graded = 0;
      for (int c = 0; c < run.cardCount(); c++) {
        Integer at = index.get(run.oracle[c]);
        if (at == null) {
          at = names.size();
          index.put(run.oracle[c], at);
          names.add(run.name[c]);
          totals.add(new int[3]);
          blend.add(new double[2]);
        }
        totals.get(at)[0] += run.deckCount[c];
        totals.get(at)[1] += run.eventCount[c];
        Double score = run.score("constructed-score", "score", c);
        if (score != null) {
          graded++;
          totals.get(at)[2]++;
          blend.get(at)[0] += score * weight;
          blend.get(at)[1] += weight;
        }
      }
      Map<String, Object> component = new LinkedHashMap<>();
      component.put("decks", decks);
      component.put("output", "score");
      component.put("weight", weight);
      component.put("method_id", "constructed-score");
      component.put("format_name", run.formatName);
      component.put("graded_cards", graded);
      component.put("score_run_id", run.scoreRunId);
      component.put("players_per_game", run.playersPerGame);
      component.put("window_starts_on", run.startsOn.toString());
      component.put("window_ends_before", run.endsBefore.toString());
      components.add(component);
    }
    int cards = names.size();
    GeneratedRun run = new GeneratedRun();
    run.overall = true;
    run.formatName = "Overall";
    run.schemaVersion = "overall-run-file-v1";
    run.scoreRunId = "scores-" + Ids.sha256("generated-run/" + seed + "/Overall/" + window);
    run.startsOn = start;
    run.endsBefore = end;
    run.methods = List.of(OVERALL_METHOD);
    run.oracle = index.keySet().toArray(UUID[]::new);
    run.name = names.toArray(String[]::new);
    run.scored = new boolean[cards];
    run.deckCount = new int[cards];
    run.eventCount = new int[cards];
    run.topCutCount = new Integer[cards];
    run.topCutKnown = new int[cards];
    run.archetypeLabel = new String[cards];
    run.archetypeDeckCount = new int[cards];
    run.labelledDeckCount = new int[cards];
    run.scores = new double[1][1][cards];
    run.inputs = new double[1][3][cards];
    int scoredCards = 0;
    for (int c = 0; c < cards; c++) {
      run.deckCount[c] = totals.get(c)[0];
      run.eventCount[c] = totals.get(c)[1];
      run.scored[c] = totals.get(c)[2] > 0;
      if (run.scored[c]) scoredCards++;
      double value = blend.get(c)[1] > 0 ? blend.get(c)[0] / blend.get(c)[1] : Double.NaN;
      run.scores[0][0][c] = Double.isNaN(value) ? Double.NaN : Math.round(value * 10) / 10.0;
      run.inputs[0][0][c] = value;
      run.inputs[0][1][c] = Math.min(1, blend.get(c)[1]);
      run.inputs[0][2][c] = totals.get(c)[2];
    }
    // The totals add up the formats' own, as score-overall reports them.
    Map<String, Object> totalsJson = new LinkedHashMap<>();
    totalsJson.put("decks", totalDecks);
    for (String total : List.of("events", "matches", "players", "top_cut_decks"))
      totalsJson.put(total, formats.stream().mapToLong(f -> totalOf(f, total)).sum());
    totalsJson.put("formats", formats.size());
    Map<String, Object> cohort = new LinkedHashMap<>();
    cohort.put("totals", totalsJson);
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("cohort", cohort);
    summary.put(
        "population",
        Map.of(
            "rule",
            "cards-graded-in-any-format-v1",
            "scored_cards",
            scoredCards,
            "excluded_cards",
            List.of()));
    summary.put(
        "method_identities",
        List.of(
            List.of(
                OVERALL_METHOD.id(),
                OVERALL_METHOD.version(),
                Ids.sha256(OVERALL_METHOD.version()))));
    summary.put("components", components);
    run.summary = summary;
    return run;
  }

  @SuppressWarnings("unchecked")
  private static long totalOf(GeneratedRun run, String total) {
    var cohort = (Map<String, Object>) run.summary.get("cohort");
    var totals = (Map<String, Object>) cohort.get("totals");
    return ((Number) totals.get(total)).longValue();
  }

  /** A card in a format's pool: a catalog card's index, or -1 - k for the k-th card outside it. */
  private static final class Builder {
    final GeneratedCatalog catalog;
    final FormatProfile profile;
    final int window;
    final boolean listsDecks;
    final long seed;
    final SplittableRandom random;
    final LocalDate endsBefore;
    final LocalDate startsOn;

    int[] pool;
    double[] cumulative;
    String[] labels = new String[0];
    int[][] cores = new int[0][];
    int[][] commanderSets = new int[0][];
    double[] labelCumulative;

    Builder(GeneratedCatalog catalog, FormatProfile profile, int window, int windows, long seed) {
      this.catalog = catalog;
      this.profile = profile;
      this.window = window;
      this.listsDecks = window == windows - 1;
      this.seed = seed;
      this.random = Ids.random(seed, "run/" + profile.name() + "/" + window);
      this.endsBefore = LATEST_END.minusMonths(windows - 1L - window);
      this.startsOn = endsBefore.minusDays(300 + Math.floorMod(profile.name().hashCode(), 700));
    }

    UUID oracle(int ref) {
      return ref >= 0
          ? catalog.cards().get(ref).oracleId()
          : Ids.uuid(seed, "outside/" + profile.name(), -1L - ref);
    }

    String name(int ref) {
      return ref >= 0 ? catalog.cards().get(ref).name() : "Unreleased Card " + (-ref);
    }

    boolean basic(int ref) {
      return ref >= 0 && catalog.cards().get(ref).basicLand();
    }

    GeneratedRun build() {
      choosePool();
      chooseArchetypes();
      List<Deck> decks = drawDecks();
      return count(decks);
    }

    /** The format's pool stays across windows; its popularity order shifts a little per window. */
    void choosePool() {
      SplittableRandom poolRandom = Ids.random(seed, "pool/" + profile.name());
      List<Integer> playable = new ArrayList<>();
      List<Integer> legends = new ArrayList<>();
      for (Card card : catalog.cards()) {
        if (!card.playable() || card.basicLand()) continue;
        playable.add(card.index());
        if (card.legendaryCreature()) legends.add(card.index());
      }
      shuffle(playable, poolRandom);
      shuffle(legends, poolRandom);
      int size = Math.min(profile.cards(), playable.size());
      Set<Integer> chosen = new HashSet<>();
      List<Integer> ordered = new ArrayList<>();
      // Commanders come first so their archetypes can always name one.
      if (profile.commander())
        for (int i = 0; i < Math.min(legends.size(), profile.archetypes() * 2); i++)
          if (chosen.add(legends.get(i))) ordered.add(legends.get(i));
      for (int i = 0; ordered.size() < size && i < playable.size(); i++)
        if (chosen.add(playable.get(i))) ordered.add(playable.get(i));
      // One card in two hundred is not in the catalog: rankings must still show it.
      int outside = Math.max(1, size / 200);
      for (int k = 0; k < outside; k++)
        ordered.set(ordered.size() - 1 - k * 7 % ordered.size(), -1 - k);
      pool = ordered.stream().mapToInt(Integer::intValue).toArray();
      // Popularity: a Zipf curve over a per-window jittered order of the pool.
      Integer[] order = new Integer[pool.length];
      double[] key = new double[pool.length];
      for (int i = 0; i < pool.length; i++) {
        order[i] = i;
        key[i] = i + random.nextGaussian() * pool.length * 0.04;
      }
      Arrays.sort(order, Comparator.comparingDouble(i -> key[i]));
      int[] shifted = new int[pool.length];
      for (int i = 0; i < pool.length; i++) shifted[i] = pool[order[i]];
      pool = shifted;
      cumulative = zipf(pool.length, 0.85, 8);
    }

    void chooseArchetypes() {
      int count = profile.archetypes();
      if (count == 0) return;
      List<String> names = new ArrayList<>();
      List<int[]> coreList = new ArrayList<>();
      List<int[]> commanderList = new ArrayList<>();
      Set<String> used = new HashSet<>();
      SplittableRandom labelRandom = Ids.random(seed, "archetypes/" + profile.name());
      // Commanders are the pool's legendary creatures, by slot in the popularity order.
      List<Integer> legends = new ArrayList<>();
      for (int slot = 0; slot < pool.length; slot++)
        if (pool[slot] >= 0 && catalog.cards().get(pool[slot]).legendaryCreature())
          legends.add(slot);
      int legend = 0;
      for (int a = 0; names.size() < count && a < count * 4; a++) {
        String label;
        int[] commanders = new int[0];
        if (profile.commander()) {
          if (legend >= legends.size()) break;
          boolean partners = labelRandom.nextDouble() < 0.12 && legend + 1 < legends.size();
          commanders =
              partners
                  ? new int[] {legends.get(legend), legends.get(legend + 1)}
                  : new int[] {legends.get(legend)};
          legend += commanders.length;
          StringBuilder joined = new StringBuilder();
          for (int c : commanders)
            joined.append(joined.isEmpty() ? "" : " + ").append(name(pool[c]));
          label = joined.toString();
        } else {
          label =
              GUILDS[labelRandom.nextInt(GUILDS.length)]
                  + " "
                  + PLANS[labelRandom.nextInt(PLANS.length)];
          if (labelRandom.nextDouble() < 0.05) label = label + " (Ünïcode)";
        }
        if (!used.add(label)) continue;
        names.add(label);
        commanderList.add(commanders);
        int[] core = new int[Math.min(pool.length, Math.max(12, profile.deckSize()))];
        for (int i = 0; i < core.length; i++) core[i] = labelRandom.nextInt(pool.length);
        coreList.add(core);
      }
      labels = names.toArray(String[]::new);
      cores = coreList.toArray(int[][]::new);
      commanderSets = commanderList.toArray(int[][]::new);
      labelCumulative = zipf(labels.length, 1.0, 1);
    }

    List<Deck> drawDecks() {
      int decks = profile.decks();
      int events = Math.max(1, Math.min(profile.events(), decks));
      long days = Math.max(1, ChronoUnit.DAYS.between(startsOn, endsBefore));
      LocalDate[] eventDates = new LocalDate[events];
      Integer[] eventPlayers = new Integer[events];
      int[] eventSizes = new int[events];
      String[] eventNames = new String[events];
      String[] eventUrls = new String[events];
      int[] eventOf = new int[decks];
      for (int d = 0; d < decks; d++)
        eventSizes[eventOf[d] = d < events ? d : random.nextInt(events)]++;
      String slug = profile.name().toLowerCase().replaceAll("[^a-z0-9]+", "-");
      for (int e = 0; e < events; e++) {
        // Newer events are more frequent, as the source grew.
        eventDates[e] = startsOn.plusDays((long) (days * Math.sqrt(random.nextDouble())));
        eventPlayers[e] =
            random.nextDouble() < 0.02
                ? null
                : eventSizes[e] + random.nextInt(eventSizes[e] / 3 + 2);
        eventNames[e] =
            random.nextDouble() < 0.03
                ? null
                : (e % 7 == 0 ? "Ligue Québécoise " : "Weekly " + profile.name() + " Showdown ")
                    + "#"
                    + (e + 1);
        eventUrls[e] =
            random.nextDouble() < 0.02
                ? null
                : "https://topdeck.gg/bracket/" + slug + "-" + window + "-" + e;
      }
      int[] stamp = new int[pool.length];
      Arrays.fill(stamp, -1);
      List<Deck> drafts = new ArrayList<>(decks);
      for (int d = 0; d < decks; d++) {
        int event = eventOf[d];
        int label = -1;
        if (labels.length > 0 && (profile.commander() || random.nextDouble() < 0.9))
          label = pick(labelCumulative);
        List<Integer> main = new ArrayList<>();
        List<Short> copies = new ArrayList<>();
        int[] commanders = new int[0];
        if (label >= 0 && profile.commander()) {
          commanders = commanderSets[label];
          for (int c : commanders) {
            stamp[c] = d;
            main.add(c);
            copies.add((short) 1);
          }
        }
        int size =
            Math.min(
                pool.length - 2,
                Math.max(
                    8, (int) Math.round(profile.deckSize() * (0.85 + random.nextDouble() * 0.3))));
        int guard = 0;
        while (main.size() < size && guard++ < size * 20) {
          int slot =
              label >= 0 && random.nextDouble() < 0.4
                  ? cores[label][random.nextInt(cores[label].length)]
                  : pick(cumulative);
          if (stamp[slot] == d) continue;
          stamp[slot] = d;
          main.add(slot);
          copies.add(
              profile.singleton()
                  ? 1
                  : (short) (random.nextDouble() < 0.6 ? 4 : 1 + random.nextInt(3)));
        }
        // Basic lands, in main decks only; their many copies are what playsets measure against.
        int basics = profile.name().equals("Sealed") ? 2 : random.nextInt(4);
        List<Integer> mainRefs = new ArrayList<>();
        for (int slot : main) mainRefs.add(pool[slot]);
        Set<Integer> basicsChosen = new HashSet<>();
        for (int b = 0; b < basics; b++) {
          int land = random.nextInt(5);
          if (!basicsChosen.add(land)) continue;
          mainRefs.add(land);
          copies.add((short) (1 + random.nextInt(profile.singleton() ? 20 : 12)));
        }
        int players = eventPlayers[event] == null ? eventSizes[event] : eventPlayers[event];
        Integer rank = random.nextDouble() < 0.05 ? null : 1 + random.nextInt(Math.max(1, players));
        Boolean topCut =
            rank == null || random.nextDouble() < 0.12 ? null : rank <= (players >= 16 ? 8 : 4);
        Integer wins = null;
        Integer losses = null;
        Integer draws = null;
        if (random.nextDouble() >= 0.08) {
          int rounds = Math.max(1, (int) Math.ceil(Math.log(Math.max(2, players)) / Math.log(2)));
          wins = random.nextInt(rounds + 1);
          draws =
              profile.playersPerGame() > 2
                  ? random.nextInt(rounds - wins + 1)
                  : random.nextDouble() < 0.1 ? 1 : 0;
          losses = Math.max(0, rounds - wins - draws);
        }
        UUID[] sideboard = null;
        String[] sideNames = null;
        short[] sideCopies = null;
        if (!profile.commander() && !profile.singleton() && random.nextDouble() < 0.7) {
          int count = 4 + random.nextInt(5);
          Set<Integer> picked = new HashSet<>();
          List<UUID> ids = new ArrayList<>();
          List<String> names = new ArrayList<>();
          List<Short> counts = new ArrayList<>();
          for (int s = 0; s < count; s++) {
            // A sideboard card may be in no main deck of the run: then only its name is known.
            int ref =
                random.nextDouble() < 0.8
                    ? pool[pick(cumulative)]
                    : catalog.cards().get(random.nextInt(catalog.cards().size())).index();
            if (!picked.add(ref)) continue;
            ids.add(oracle(ref));
            names.add(name(ref));
            counts.add((short) (1 + random.nextInt(3)));
          }
          sideboard = ids.toArray(UUID[]::new);
          sideNames = names.toArray(String[]::new);
          sideCopies = shorts(counts);
        }
        int[] commanderRefs = new int[commanders.length];
        for (int c = 0; c < commanders.length; c++) commanderRefs[c] = pool[commanders[c]];
        drafts.add(
            new Deck(
                d,
                "topdeck-" + slug + "-w" + window + "-d" + d,
                "topdeck-" + slug + "-w" + window + "-e" + event,
                eventNames[event],
                eventUrls[event],
                eventDates[event],
                eventPlayers[event],
                label >= 0 ? labels[label] : null,
                rank,
                topCut,
                wins,
                losses,
                draws,
                mainRefs.stream().mapToInt(Integer::intValue).toArray(),
                shorts(copies),
                commanderRefs,
                sideboard,
                sideNames,
                sideCopies));
      }
      // Positions run newest event first, an event's decks together.
      drafts.sort(
          Comparator.comparing(Deck::occurredOn, Comparator.reverseOrder())
              .thenComparing(Deck::eventId)
              .thenComparingInt(Deck::position));
      return drafts;
    }

    /** Counts every card and archetype statistic from the decks; refs become run card indices. */
    GeneratedRun count(List<Deck> drafts) {
      // Run cards: every card some deck plays, in pool order, then the basics.
      Map<Integer, Integer> cardOf = new HashMap<>();
      List<Integer> refs = new ArrayList<>();
      for (Deck deck : drafts)
        for (int ref : deck.mainboard())
          if (!cardOf.containsKey(ref)) {
            cardOf.put(ref, refs.size());
            refs.add(ref);
          }
      int cards = refs.size();
      int decks = drafts.size();
      LocalDate seriesStart = endsBefore.minusDays((long) SERIES * PERIOD_DAYS);
      int[] fieldSeries = new int[SERIES];
      int[] deckCount = new int[cards];
      int[] eventCount = new int[cards];
      String[] lastEvent = new String[cards];
      int[] topCutKnown = new int[cards];
      int[] topCuts = new int[cards];
      int[] labelled = new int[cards];
      int[] copiesTotal = new int[cards];
      int[] recordDecks = new int[cards];
      int[] wins = new int[cards];
      int[] losses = new int[cards];
      int[] draws = new int[cards];
      int[][] series = new int[cards][SERIES];
      int[] recent = new int[cards];
      int[] early = new int[cards];
      List<Map<Integer, Integer>> labelCounts = new ArrayList<>(cards);
      for (int c = 0; c < cards; c++) labelCounts.add(new HashMap<>());
      int[][] positions = new int[cards][];
      short[][] copies = new short[cards][];
      int[] fill = new int[cards];
      for (Deck deck : drafts) for (int ref : deck.mainboard()) deckCount[cardOf.get(ref)]++;
      for (int c = 0; c < cards; c++) {
        positions[c] = new int[deckCount[c]];
        copies[c] = new short[deckCount[c]];
      }
      Map<String, Integer> labelIndex = new HashMap<>();
      for (int l = 0; l < labels.length; l++) labelIndex.put(labels[l], l);
      int fieldTopKnown = 0;
      int fieldTop = 0;
      int fieldWins = 0;
      int fieldLosses = 0;
      int fieldDraws = 0;
      int fieldRecordDecks = 0;
      Set<String> fieldEvents = new HashSet<>();
      long players = 0;
      Set<String> seenEvents = new HashSet<>();
      List<Deck> decksOut = new ArrayList<>(listsDecks ? decks : 0);
      for (int position = 0; position < decks; position++) {
        Deck deck = drafts.get(position);
        int bucket =
            (int)
                Math.floorDiv(ChronoUnit.DAYS.between(seriesStart, deck.occurredOn()), PERIOD_DAYS);
        boolean inSeries = bucket >= 0 && bucket < SERIES;
        if (inSeries) fieldSeries[bucket]++;
        fieldEvents.add(deck.eventId());
        if (seenEvents.add(deck.eventId()) && deck.players() != null) players += deck.players();
        if (deck.madeTopCut() != null) {
          fieldTopKnown++;
          if (deck.madeTopCut()) fieldTop++;
        }
        if (deck.wins() != null) {
          fieldRecordDecks++;
          fieldWins += deck.wins();
          fieldLosses += deck.losses();
          fieldDraws += deck.draws();
        }
        int[] main = new int[deck.mainboard().length];
        for (int i = 0; i < main.length; i++) {
          int c = cardOf.get(deck.mainboard()[i]);
          main[i] = c;
          positions[c][fill[c]] = position;
          copies[c][fill[c]++] = deck.mainboardCopies()[i];
          copiesTotal[c] += deck.mainboardCopies()[i];
          if (!deck.eventId().equals(lastEvent[c])) {
            eventCount[c]++;
            lastEvent[c] = deck.eventId();
          }
          if (deck.madeTopCut() != null) {
            topCutKnown[c]++;
            if (deck.madeTopCut()) topCuts[c]++;
          }
          if (deck.archetype() != null) {
            labelled[c]++;
            labelCounts.get(c).merge(labelIndex.get(deck.archetype()), 1, Integer::sum);
          }
          if (deck.wins() != null) {
            recordDecks[c]++;
            wins[c] += deck.wins();
            losses[c] += deck.losses();
            draws[c] += deck.draws();
          }
          if (inSeries) {
            series[c][bucket]++;
            if (bucket >= SERIES - 3) recent[c]++;
            if (bucket < 3) early[c]++;
          }
        }
        if (listsDecks) {
          int[] commanders = new int[deck.commanders().length];
          for (int i = 0; i < commanders.length; i++)
            commanders[i] = cardOf.get(deck.commanders()[i]);
          decksOut.add(
              new Deck(
                  position,
                  deck.sourceDeckId(),
                  deck.eventId(),
                  deck.eventName(),
                  deck.eventUrl(),
                  deck.occurredOn(),
                  deck.players(),
                  deck.archetype(),
                  deck.finalRank(),
                  deck.madeTopCut(),
                  deck.wins(),
                  deck.losses(),
                  deck.draws(),
                  main,
                  deck.mainboardCopies(),
                  commanders,
                  deck.sideboard(),
                  deck.sideboardNames(),
                  deck.sideboardCopies()));
        }
      }
      int fieldGames = fieldWins + fieldLosses + fieldDraws;
      double fieldWinRate = fieldGames == 0 ? 0 : (double) fieldWins / fieldGames;
      double fieldTopRate = fieldTopKnown == 0 ? 0 : (double) fieldTop / fieldTopKnown;
      int fieldRecent = Arrays.stream(fieldSeries, SERIES - 3, SERIES).sum();
      int fieldEarly = Arrays.stream(fieldSeries, 0, 3).sum();

      GeneratedRun run = new GeneratedRun();
      run.formatName = profile.name();
      run.schemaVersion = "score-run-file-v2";
      run.scoreRunId =
          "scores-" + Ids.sha256("generated-run/" + seed + "/" + profile.name() + "/" + window);
      run.startsOn = startsOn;
      run.endsBefore = endsBefore;
      run.playersPerGame = profile.playersPerGame();
      run.methods = FORMAT_METHODS;
      run.oracle = new UUID[cards];
      run.name = new String[cards];
      run.scored = new boolean[cards];
      run.deckCount = deckCount;
      run.eventCount = eventCount;
      run.topCutCount = new Integer[cards];
      run.topCutKnown = topCutKnown;
      run.archetypeLabel = new String[cards];
      run.archetypeDeckCount = new int[cards];
      run.labelledDeckCount = labelled;
      run.mainboardCopies = new Integer[cards];
      run.recordDecks = new Integer[cards];
      run.recordWins = new Integer[cards];
      run.recordLosses = new Integer[cards];
      run.recordDraws = new Integer[cards];
      run.winRate = new Double[cards];
      run.winRateDelta = new Double[cards];
      run.winRateCi95 = new Double[cards];
      run.topCutLift = new Double[cards];
      run.shareDelta = new Double[cards];
      run.series = series;
      run.archetypeCount = new Integer[cards];
      if (listsDecks) {
        run.deckPositions = positions;
        run.deckCopies = copies;
        run.decks = decksOut;
      }
      List<CardArchetype> cardArchetypes = new ArrayList<>();
      int most = Arrays.stream(deckCount).max().orElse(1);
      for (int c = 0; c < cards; c++) {
        int ref = refs.get(c);
        run.oracle[c] = oracle(ref);
        run.name[c] = name(ref);
        run.scored[c] = !basic(ref);
        run.topCutCount[c] = topCutKnown[c] == 0 ? null : topCuts[c];
        run.mainboardCopies[c] = copiesTotal[c];
        run.recordDecks[c] = recordDecks[c];
        run.recordWins[c] = wins[c];
        run.recordLosses[c] = losses[c];
        run.recordDraws[c] = draws[c];
        int games = wins[c] + losses[c] + draws[c];
        if (games > 0) {
          double rate = (double) wins[c] / games;
          run.winRate[c] = round(rate);
          run.winRateDelta[c] = round(Math.max(-1, Math.min(1, rate - fieldWinRate)));
          run.winRateCi95[c] = round(Math.min(1, 1.96 * Math.sqrt(rate * (1 - rate) / games)));
        }
        if (topCutKnown[c] > 0 && fieldTopRate > 0)
          run.topCutLift[c] = round((double) topCuts[c] / topCutKnown[c] / fieldTopRate);
        run.shareDelta[c] = round(share(recent[c], fieldRecent) - share(early[c], fieldEarly));
        List<Map.Entry<Integer, Integer>> byCount = new ArrayList<>(labelCounts.get(c).entrySet());
        byCount.sort(
            Map.Entry.<Integer, Integer>comparingByValue()
                .reversed()
                .thenComparing(e -> labels[e.getKey()]));
        run.archetypeCount[c] = byCount.size();
        if (!byCount.isEmpty()) {
          run.archetypeLabel[c] = labels[byCount.getFirst().getKey()];
          run.archetypeDeckCount[c] = byCount.getFirst().getValue();
        }
        for (int p = 0; p < Math.min(3, byCount.size()); p++)
          cardArchetypes.add(
              new CardArchetype(
                  c, p + 1, labels[byCount.get(p).getKey()], byCount.get(p).getValue()));
      }
      run.cardArchetypes = cardArchetypes;
      scoreCards(run, most, decks);
      run.archetypes =
          describeArchetypes(
              drafts,
              cardOf,
              run,
              fieldWinRate,
              fieldTopRate,
              seriesStart,
              fieldRecent,
              fieldEarly);
      run.summary =
          summary(
              run,
              decks,
              fieldEvents.size(),
              players,
              fieldTop,
              fieldTopKnown,
              fieldRecordDecks,
              fieldWins,
              fieldLosses,
              fieldDraws,
              fieldWinRate,
              fieldTopRate,
              fieldSeries,
              seriesStart);
      return run;
    }

    void scoreCards(GeneratedRun run, int most, int decks) {
      int cards = run.cardCount();
      List<Method> methods = run.methods;
      run.scores = new double[methods.size()][][];
      run.inputs = new double[methods.size()][][];
      for (int m = 0; m < methods.size(); m++) {
        run.scores[m] = new double[methods.get(m).outputs().size()][cards];
        run.inputs[m] = new double[methods.get(m).inputs().size()][cards];
      }
      for (int c = 0; c < cards; c++) {
        double strength = Math.log1p(run.deckCount[c]) / Math.log1p(Math.max(1, most));
        double lift = run.topCutLift[c] == null ? 1 : run.topCutLift[c];
        for (int m = 0; m < methods.size(); m++) {
          for (int o = 0; o < run.scores[m].length; o++) {
            double value =
                switch (methods.get(m).id()) {
                  case "max-ratio" -> (double) run.deckCount[c] / Math.max(1, most);
                  case "foundation" -> o == 3 ? random.nextDouble() * 2 - 1 : random.nextDouble();
                  default ->
                      100
                          * Math.min(
                              1, strength * (0.6 + 0.2 * lift) + random.nextGaussian() * 0.08);
                };
            // One decimal: ties exist, as in production, so ranks are shared.
            value =
                Math.round(
                        Math.max(methods.get(m).id().equals("foundation") && o == 3 ? -1 : 0, value)
                            * 10)
                    / 10.0;
            run.scores[m][o][c] = random.nextDouble() < 0.03 ? Double.NaN : value;
          }
          for (int i = 0; i < run.inputs[m].length; i++)
            run.inputs[m][i][c] =
                random.nextDouble() < 0.02 ? Double.NaN : round(random.nextDouble() * (i + 1));
        }
      }
    }

    List<Archetype> describeArchetypes(
        List<Deck> drafts,
        Map<Integer, Integer> cardOf,
        GeneratedRun run,
        double fieldWinRate,
        double fieldTopRate,
        LocalDate seriesStart,
        int fieldRecent,
        int fieldEarly) {
      if (labels.length == 0) return List.of();
      int count = labels.length;
      int[] deckCount = new int[count];
      Set<String>[] events = newSets(count);
      int[] topKnown = new int[count];
      int[] tops = new int[count];
      int[] recordDecks = new int[count];
      int[] wins = new int[count];
      int[] losses = new int[count];
      int[] draws = new int[count];
      int[][] series = new int[count][SERIES];
      Map<String, Integer> labelIndex = new HashMap<>();
      for (int l = 0; l < count; l++) labelIndex.put(labels[l], l);
      for (Deck deck : drafts) {
        if (deck.archetype() == null) continue;
        int l = labelIndex.get(deck.archetype());
        deckCount[l]++;
        events[l].add(deck.eventId());
        if (deck.madeTopCut() != null) {
          topKnown[l]++;
          if (deck.madeTopCut()) tops[l]++;
        }
        if (deck.wins() != null) {
          recordDecks[l]++;
          wins[l] += deck.wins();
          losses[l] += deck.losses();
          draws[l] += deck.draws();
        }
        int bucket =
            (int)
                Math.floorDiv(ChronoUnit.DAYS.between(seriesStart, deck.occurredOn()), PERIOD_DAYS);
        if (bucket >= 0 && bucket < SERIES) series[l][bucket]++;
      }
      List<Archetype> archetypes = new ArrayList<>();
      for (int l = 0; l < count; l++) {
        if (deckCount[l] == 0) continue;
        Set<UUID> core = new java.util.LinkedHashSet<>();
        for (int slot : cores[l])
          if (cardOf.containsKey(pool[slot])) core.add(run.oracle[cardOf.get(pool[slot])]);
        UUID[] commanders = new UUID[commanderSets[l].length];
        for (int c = 0; c < commanders.length; c++)
          commanders[c] = oracle(pool[commanderSets[l][c]]);
        int games = wins[l] + losses[l] + draws[l];
        Double rate = games == 0 ? null : round((double) wins[l] / games);
        int recent = Arrays.stream(series[l], SERIES - 3, SERIES).sum();
        int early = Arrays.stream(series[l], 0, 3).sum();
        archetypes.add(
            new Archetype(
                labels[l],
                deckCount[l],
                core.toArray(UUID[]::new),
                commanders,
                events[l].size(),
                topKnown[l] == 0 ? null : tops[l],
                topKnown[l],
                recordDecks[l],
                wins[l],
                losses[l],
                draws[l],
                rate,
                rate == null ? null : round(Math.max(-1, Math.min(1, rate - fieldWinRate))),
                rate == null
                    ? null
                    : round(Math.min(1, 1.96 * Math.sqrt(rate * (1 - rate) / games))),
                topKnown[l] == 0 || fieldTopRate == 0
                    ? null
                    : round((double) tops[l] / topKnown[l] / fieldTopRate),
                round(share(recent, fieldRecent) - share(early, fieldEarly)),
                series[l]));
      }
      return archetypes;
    }

    Map<String, Object> summary(
        GeneratedRun run,
        int decks,
        int events,
        long players,
        int topCut,
        int topKnown,
        int recordDecks,
        int wins,
        int losses,
        int draws,
        double winRate,
        double topRate,
        int[] series,
        LocalDate seriesStart) {
      Map<String, Object> totals = new LinkedHashMap<>();
      totals.put("decks", decks);
      totals.put("events", events);
      totals.put("matches", (wins + losses + draws) / Math.max(1, profile.playersPerGame() - 1));
      totals.put("players", players);
      totals.put("record_decks", recordDecks);
      totals.put("top_cut_decks", topCut);
      totals.put("top_cut_known_decks", topKnown);
      Map<String, Object> rules = new LinkedHashMap<>();
      rules.put("hash", Ids.sha256(run.scoreRunId + "/rules"));
      rules.put(
          "version",
          "topdeck-" + profile.name().toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-v1");
      rules.put("starts_on", startsOn.toString());
      rules.put("ends_before", endsBefore.toString());
      rules.put("format_name", profile.name());
      rules.put("players_per_game", profile.playersPerGame());
      Map<String, Object> performance = new LinkedHashMap<>();
      performance.put(
          "record", Map.of("wins", wins, "decks", recordDecks, "draws", draws, "losses", losses));
      performance.put("win_rate", round(winRate));
      performance.put("top_cut_rate", round(topRate));
      performance.put("players_per_game", profile.playersPerGame());
      Map<String, Object> seriesJson = new LinkedHashMap<>();
      seriesJson.put("decks", series);
      seriesJson.put("starts_on", seriesStart.toString());
      seriesJson.put("period_days", PERIOD_DAYS);
      Map<String, Object> cohort = new LinkedHashMap<>();
      cohort.put("rules", rules);
      cohort.put("events", events);
      cohort.put("series", seriesJson);
      cohort.put("totals", totals);
      cohort.put("archetypes", run.archetypes.size());
      cohort.put("performance", performance);
      cohort.put("excluded_events", List.of());
      int scored = 0;
      for (boolean value : run.scored) if (value) scored++;
      Map<String, Object> population = new LinkedHashMap<>();
      population.put("rule", "mainboard-cards-without-basic-lands-v1");
      population.put("scored_cards", scored);
      population.put("excluded_cards", CatalogGenerator.BASICS);
      Map<String, Object> summary = new LinkedHashMap<>();
      summary.put("cohort", cohort);
      summary.put("raw_files", List.of());
      summary.put("population", population);
      summary.put(
          "method_identities",
          run.methods.stream()
              .map(m -> List.of(m.id(), m.version(), Ids.sha256(m.version())))
              .toList());
      return summary;
    }

    int pick(double[] cumulativeWeights) {
      int found =
          Arrays.binarySearch(
              cumulativeWeights,
              random.nextDouble() * cumulativeWeights[cumulativeWeights.length - 1]);
      return Math.min(cumulativeWeights.length - 1, found >= 0 ? found : -found - 1);
    }
  }

  static double[] zipf(int size, double exponent, double offset) {
    double[] cumulative = new double[size];
    double total = 0;
    for (int i = 0; i < size; i++) cumulative[i] = total += 1 / Math.pow(i + offset, exponent);
    return cumulative;
  }

  static double share(int part, int whole) {
    return whole == 0 ? 0 : (double) part / whole;
  }

  static double round(double value) {
    return Math.round(value * 10_000) / 10_000.0;
  }

  static short[] shorts(List<Short> values) {
    short[] result = new short[values.size()];
    for (int i = 0; i < result.length; i++) result[i] = values.get(i);
    return result;
  }

  static <T> void shuffle(List<T> list, SplittableRandom random) {
    for (int i = list.size() - 1; i > 0; i--)
      java.util.Collections.swap(list, i, random.nextInt(i + 1));
  }

  @SuppressWarnings("unchecked")
  static Set<String>[] newSets(int count) {
    Set<String>[] sets = new Set[count];
    for (int i = 0; i < count; i++) sets[i] = new HashSet<>();
    return sets;
  }
}

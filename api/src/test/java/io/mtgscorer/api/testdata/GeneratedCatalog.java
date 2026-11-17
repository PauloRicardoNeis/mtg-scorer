package io.mtgscorer.api.testdata;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/** A generated catalog snapshot: its cards with their faces, printings and images. */
public record GeneratedCatalog(String snapshotId, long seed, List<Card> cards) {

  static final OffsetDateTime RETRIEVED_AT =
      OffsetDateTime.of(2026, 9, 27, 21, 5, 46, 0, ZoneOffset.UTC);
  static final String RAW_REF = "scryfall/default-cards/20260927T210546Z";

  public record Card(
      int index,
      UUID oracleId,
      String name,
      String nameKey,
      String layout,
      String manaCost,
      Double manaValue,
      String oracleText,
      String typeLine,
      List<String> colors,
      List<String> colorIdentity,
      List<Face> faces,
      List<Printing> printings,
      boolean basicLand,
      boolean legendaryCreature) {

    /** Cards a constructed or commander deck can play; tokens and art cards cannot. */
    public boolean playable() {
      return !Set.of(
              "token",
              "double_faced_token",
              "art_series",
              "planar",
              "scheme",
              "vanguard",
              "emblem",
              "front_card")
          .contains(layout);
    }

    /** The type line a listing shows: the card's, else its faces' joined by " // ". */
    public String shownTypeLine() {
      if (typeLine != null) return typeLine;
      if (faces.isEmpty()) return null;
      return faces.stream().map(Face::typeLine).collect(Collectors.joining(" // "));
    }

    /** The canonical name key first, then each face name key not already listed. */
    public Map<String, String> aliases() {
      Map<String, String> keys = new LinkedHashMap<>();
      keys.put(nameKey, "canonical");
      for (Face face : faces)
        keys.putIfAbsent(io.mtgscorer.api.catalog.NameKey.normalize(face.name()), "face");
      return keys;
    }
  }

  public record Face(
      int faceIndex,
      String name,
      String manaCost,
      String oracleText,
      String typeLine,
      List<String> colors) {}

  public record Printing(
      UUID scryfallId,
      String setCode,
      String setName,
      String collectorNumber,
      String rarity,
      LocalDate releasedOn,
      String language,
      List<String> games,
      List<Image> images) {}

  public record Image(int slot, String sourceUri, String artist) {}

  public int printingCount() {
    return cards.stream().mapToInt(card -> card.printings().size()).sum();
  }

  public int faceCount() {
    return cards.stream().mapToInt(card -> card.faces().size()).sum();
  }

  public int aliasCount() {
    return cards.stream().mapToInt(card -> card.aliases().size()).sum();
  }

  public Set<String> setCodes() {
    Set<String> codes = new LinkedHashSet<>();
    for (Card card : cards)
      for (Printing printing : card.printings()) codes.add(printing.setCode());
    return codes;
  }

  /** The {@code begin_publication} header. */
  public String header(JsonMapper json) {
    Map<String, Object> header = new LinkedHashMap<>();
    header.put("catalog_snapshot_id", snapshotId);
    header.put("source", "scryfall");
    header.put("parser_version", "generated-catalog-v1");
    header.put("schema_version", "catalog-publication-v1");
    header.put("created_at", RETRIEVED_AT.toString());
    header.put(
        "selection",
        Map.of(
            "kind",
            "generated",
            "description",
            "Deterministic generated catalog, seed " + seed + "; not real cards."));
    return json.writeValueAsString(header);
  }

  /** The {@code begin_publication} manifest; promotion checks its row counts. */
  public String manifest(JsonMapper json) {
    Map<String, Object> counts = new LinkedHashMap<>();
    counts.put("cards", cards.size());
    counts.put("faces", faceCount());
    counts.put("printings", printingCount());
    counts.put("aliases", aliasCount());
    Map<String, Object> manifest = new LinkedHashMap<>();
    manifest.put("row_counts", counts);
    manifest.put("excluded_record_counts", Map.of());
    manifest.put("export_sha256", Ids.sha256(snapshotId + "/export"));
    return json.writeValueAsString(manifest);
  }

  public List<RowSet> rowSets() {
    String id = snapshotId;
    return List.of(
        new RowSet(
            "catalog.catalog_card",
            "cards",
            List.of(
                "catalog_snapshot_id",
                "oracle_id",
                "source_scryfall_id",
                "name",
                "name_key",
                "layout",
                "mana_cost",
                "mana_value",
                "oracle_text",
                "type_line",
                "colors",
                "color_identity"),
            () ->
                cards.stream()
                    .map(
                        c ->
                            new Object[] {
                              id,
                              c.oracleId(),
                              c.printings().getFirst().scryfallId(),
                              c.name(),
                              c.nameKey(),
                              c.layout(),
                              c.manaCost(),
                              c.manaValue(),
                              c.oracleText(),
                              c.typeLine(),
                              array(c.colors()),
                              array(c.colorIdentity())
                            })
                    .iterator()),
        new RowSet(
            "catalog.catalog_face",
            "faces",
            List.of(
                "catalog_snapshot_id",
                "oracle_id",
                "face_index",
                "name",
                "mana_cost",
                "oracle_text",
                "type_line",
                "colors"),
            () ->
                cards.stream()
                    .flatMap(
                        c ->
                            c.faces().stream()
                                .map(
                                    f ->
                                        new Object[] {
                                          id,
                                          c.oracleId(),
                                          f.faceIndex(),
                                          f.name(),
                                          f.manaCost(),
                                          f.oracleText(),
                                          f.typeLine(),
                                          array(f.colors())
                                        }))
                    .iterator()),
        new RowSet(
            "catalog.catalog_printing",
            "printings",
            List.of(
                "catalog_snapshot_id",
                "scryfall_id",
                "oracle_id",
                "set_code",
                "set_name",
                "collector_number",
                "rarity",
                "released_on",
                "language",
                "games",
                "source_uri",
                "retrieved_at",
                "raw_snapshot_ref",
                "raw_sha256"),
            () ->
                cards.stream()
                    .flatMap(
                        c ->
                            c.printings().stream()
                                .map(
                                    p ->
                                        new Object[] {
                                          id,
                                          p.scryfallId(),
                                          c.oracleId(),
                                          p.setCode(),
                                          p.setName(),
                                          p.collectorNumber(),
                                          p.rarity(),
                                          p.releasedOn(),
                                          p.language(),
                                          p.games().toArray(String[]::new),
                                          "https://scryfall.com/card/"
                                              + p.setCode()
                                              + "/"
                                              + p.collectorNumber(),
                                          RETRIEVED_AT,
                                          RAW_REF,
                                          Ids.sha256(p.scryfallId().toString())
                                        }))
                    .iterator()),
        new RowSet(
            "catalog.catalog_printing_image",
            null,
            List.of("catalog_snapshot_id", "scryfall_id", "image_slot", "source_uri", "artist"),
            () ->
                cards.stream()
                    .flatMap(c -> c.printings().stream())
                    .flatMap(
                        p ->
                            p.images().stream()
                                .map(
                                    i ->
                                        new Object[] {
                                          id, p.scryfallId(), i.slot(), i.sourceUri(), i.artist()
                                        }))
                    .iterator()),
        new RowSet(
            "catalog.catalog_alias",
            "aliases",
            List.of("catalog_snapshot_id", "oracle_id", "alias_key", "kind"),
            () ->
                cards.stream()
                    .flatMap(
                        c ->
                            c.aliases().entrySet().stream()
                                .map(
                                    a -> new Object[] {id, c.oracleId(), a.getKey(), a.getValue()}))
                    .iterator()));
  }

  private static String[] array(List<String> values) {
    return values == null ? null : values.toArray(String[]::new);
  }

  /** Cards in index order whose printings include one matching every given condition. */
  public List<Card> withPrinting(java.util.function.Predicate<Printing> condition) {
    List<Card> matching = new ArrayList<>();
    for (Card card : cards) if (card.printings().stream().anyMatch(condition)) matching.add(card);
    return matching;
  }
}

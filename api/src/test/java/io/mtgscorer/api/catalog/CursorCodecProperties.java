package io.mtgscorer.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.mtgscorer.api.error.CatalogProblem;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Cursors round-trip for every valid request and bind to exactly what they were made for. */
class CursorCodecProperties {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String DEFAULT_SNAPSHOT = "catalog-abc";
  private static final List<String> BOUND_PARAMETERS =
      CatalogQuery.CARD_PARAMETERS.stream()
          .filter(name -> !name.equals("cursor"))
          .sorted()
          .toList();
  private final CursorCodec codec = new CursorCodec(MAPPER);

  /** One single-field change to a decoded cursor, each of which must be refused. */
  enum Tamper {
    VERSION(json -> json.put("version", 2)),
    RESOURCE(json -> json.put("resource", "printings")),
    FILTER_HASH(json -> json.put("filter_hash", flipFirst(json.get("filter_hash").asString()))),
    SORT(json -> json.put("sort", "original_first")),
    LIMIT(json -> json.put("limit", json.get("limit").asInt() % 100 + 1)),
    SNAPSHOT(
        json ->
            json.put("catalog_snapshot_id", "other-" + json.get("catalog_snapshot_id").asString())),
    SHORTER_KEY(json -> ((ArrayNode) json.get("last_key")).remove(0)),
    LONGER_KEY(json -> ((ArrayNode) json.get("last_key")).add("extra")),
    KEY_NOT_A_UUID(json -> ((ArrayNode) json.get("last_key")).set(1, "not-a-uuid")),
    KEY_NOT_NORMALIZED(json -> ((ArrayNode) json.get("last_key")).set(0, " Not Normalized")),
    KEY_NOT_TEXT(json -> ((ArrayNode) json.get("last_key")).set(0, 7)),
    EXTRA_FIELD(json -> json.put("admin", true)),
    MISSING_FIELD(json -> json.remove("sort"));

    final Consumer<ObjectNode> change;

    Tamper(Consumer<ObjectNode> change) {
      this.change = change;
    }

    private static String flipFirst(String hex) {
      return (hex.charAt(0) == '0' ? "1" : "0") + hex.substring(1);
    }
  }

  @Provide
  Arbitrary<Map<String, List<String>>> parameters() {
    return PropertyArbitraries.cardParameters();
  }

  @Provide
  Arbitrary<String> nameKeys() {
    return PropertyArbitraries.names(40).map(NameKey::normalize).filter(key -> !key.isEmpty());
  }

  @Provide
  Arbitrary<String> uuids() {
    return PropertyArbitraries.uuids();
  }

  @Property
  void aCursorDecodesToWhatWasEncodedForAnyValidSearch(
      @ForAll("parameters") Map<String, List<String>> parameters,
      @ForAll("nameKeys") String name,
      @ForAll("uuids") String card) {
    CatalogQuery query = CatalogQuery.parse(parameters, false);
    String snapshot = Objects.requireNonNullElse(query.snapshot(), DEFAULT_SNAPSHOT);

    var cursor =
        codec.decode("cards", after(parameters, encode(query, snapshot, List.of(name, card))));

    assertThat(cursor.catalog_snapshot_id()).isEqualTo(snapshot);
    assertThat(cursor.last_key()).containsExactly(name, card);
    assertThat(cursor.limit()).isEqualTo(query.limit());
    assertThat(cursor.sort()).isEqualTo(query.sort());
  }

  @Property
  void anySingleFieldChangeIsRejected(
      @ForAll("parameters") Map<String, List<String>> parameters,
      @ForAll("nameKeys") String name,
      @ForAll("uuids") String card,
      @ForAll Tamper tamper) {
    // A changed snapshot is only detectable when the request pins one.
    Map<String, List<String>> pinned = new LinkedHashMap<>(parameters);
    pinned.putIfAbsent("catalog_snapshot_id", List.of(DEFAULT_SNAPSHOT));
    CatalogQuery query = CatalogQuery.parse(pinned, false);
    String encoded = encode(query, query.snapshot(), List.of(name, card));

    ObjectNode json = (ObjectNode) MAPPER.readTree(Base64.getUrlDecoder().decode(encoded));
    tamper.change.accept(json);
    String tampered = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes(json));

    assertRejected(() -> codec.decode("cards", after(pinned, tampered)));
  }

  @Property
  void aCursorIsAcceptedExactlyByRequestsWithTheSameBinding(
      @ForAll("parameters") Map<String, List<String>> first,
      @ForAll("parameters") Map<String, List<String>> second,
      @ForAll @IntRange(min = 0, max = 31) int pick,
      @ForAll("nameKeys") String name,
      @ForAll("uuids") String card) {
    CatalogQuery made = CatalogQuery.parse(first, false);
    String snapshot = Objects.requireNonNullElse(made.snapshot(), DEFAULT_SNAPSHOT);
    String encoded = encode(made, snapshot, List.of(name, card));
    // The later request differs in at most one parameter, so equal bindings are common.
    Map<String, List<String>> later = new LinkedHashMap<>(first);
    String changed = BOUND_PARAMETERS.get(pick % BOUND_PARAMETERS.size());
    if (second.containsKey(changed)) later.put(changed, second.get(changed));
    else later.remove(changed);
    CatalogQuery used = CatalogQuery.parse(later, false);

    boolean sameBinding =
        binding(made).equals(binding(used))
            && (used.snapshot() == null || used.snapshot().equals(snapshot));
    Throwable error = catchThrowable(() -> codec.decode("cards", after(later, encoded)));
    if (sameBinding) assertThat(error).isNull();
    else assertRejectedError(error);
  }

  @Property
  void printingCursorsRoundTripAndRefuseTheCardResource(
      @ForAll("uuids") String printing, @ForAll("snapshotIds") String snapshot) {
    Map<String, List<String>> parameters = Map.of("limit", List.of("10"));
    CatalogQuery query = CatalogQuery.parse(parameters, true);
    String encoded = codec.encode("printings", snapshot, query, List.of(printing));

    var cursor = codec.decode("printings", afterPrintings(parameters, encoded));
    assertThat(cursor.last_key()).containsExactly(printing);
    assertRejected(() -> codec.decode("cards", after(parameters, encoded)));
  }

  @Provide
  Arbitrary<String> snapshotIds() {
    return PropertyArbitraries.snapshotIds();
  }

  @Provide
  Arbitrary<String> anyCursor() {
    Arbitrary<String> base64Alphabet =
        Arbitraries.strings()
            .withCharRange('A', 'Z')
            .withCharRange('a', 'z')
            .numeric()
            .withChars('-', '_')
            .ofMinLength(1)
            .ofMaxLength(120);
    Arbitrary<String> encodedJson =
        Arbitraries.maps(
                Arbitraries.of(
                    "version",
                    "resource",
                    "catalog_snapshot_id",
                    "filter_hash",
                    "sort",
                    "limit",
                    "last_key"),
                Arbitraries.oneOf(
                    Arbitraries.integers().map(Object.class::cast),
                    Arbitraries.longs().map(Object.class::cast),
                    Arbitraries.strings().ofMaxLength(10).map(Object.class::cast),
                    Arbitraries.strings()
                        .ofMaxLength(10)
                        .list()
                        .ofMaxSize(3)
                        .map(Object.class::cast),
                    Arbitraries.just(null)))
            .ofMaxSize(7)
            .map(
                map ->
                    Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(MAPPER.writeValueAsBytes(map)));
    return Arbitraries.oneOf(base64Alphabet, encodedJson, Arbitraries.strings().ofMaxLength(40));
  }

  @Property
  void anyCursorTextIsDecodedOrRefusedAsAnInvalidCursor(@ForAll("anyCursor") String cursor) {
    Map<String, List<String>> parameters = Map.of();
    Throwable error = catchThrowable(() -> codec.decode("cards", after(parameters, cursor)));
    if (error != null) assertRejectedError(error);
  }

  private String encode(CatalogQuery query, String snapshot, List<String> key) {
    return codec.encode("cards", snapshot, query, key);
  }

  /** What a cursor binds a request to; a request equal here may continue the cursor's pages. */
  private static List<Object> binding(CatalogQuery query) {
    return Arrays.asList(
        query.q(),
        query.q() == null ? "all" : query.in(),
        query.sets(),
        query.rarities(),
        query.game(),
        query.colorIdentity(),
        query.colors(),
        query.colorMatch(),
        query.types(),
        query.typeMatch(),
        query.sort(),
        query.limit());
  }

  private static CatalogQuery after(Map<String, List<String>> parameters, String cursor) {
    Map<String, List<String>> input = new LinkedHashMap<>(parameters);
    input.put("cursor", List.of(cursor));
    return CatalogQuery.parse(input, false);
  }

  private static CatalogQuery afterPrintings(Map<String, List<String>> parameters, String cursor) {
    Map<String, List<String>> input = new LinkedHashMap<>(parameters);
    input.put("cursor", List.of(cursor));
    return CatalogQuery.parse(input, true);
  }

  private static byte[] bytes(ObjectNode json) {
    return MAPPER.writeValueAsBytes(json);
  }

  private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            CatalogProblem.class,
            problem -> assertThat(problem.code()).isEqualTo("invalid_cursor"));
  }

  private static void assertRejectedError(Throwable error) {
    assertThat(error)
        .isInstanceOfSatisfying(
            CatalogProblem.class,
            problem -> assertThat(problem.code()).isEqualTo("invalid_cursor"));
  }
}

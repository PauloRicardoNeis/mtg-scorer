package io.mtgscorer.api.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Name-key v1 invariants over generated names; NameKeyTests holds the shared vectors. */
class NameKeyProperties {
  @Provide
  Arbitrary<String> names() {
    return PropertyArbitraries.names(24);
  }

  @Property
  void aKeyIsItsOwnKey(@ForAll("names") String name) {
    // Cursor validation relies on keys being fixed points.
    String key = NameKey.normalize(name);
    assertThat(NameKey.normalize(key)).isEqualTo(key);
  }

  @Property
  void aKeyIsNormalizedLowercaseAndSingleSpaced(@ForAll("names") String name) {
    String key = NameKey.normalize(name);
    assertThat(Normalizer.isNormalized(key, Normalizer.Form.NFKC)).isTrue();
    assertThat(key).doesNotContainPattern("[A-Z\\t\\r\\n\\f\\x0B]").doesNotContain("  ");
    assertThat(key).doesNotStartWith(" ").doesNotEndWith(" ");
  }
}

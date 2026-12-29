package io.mtgscorer.api.catalog;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** Query text conformance with Python-owned name-key v1; no layout normalization here. */
public final class NameKey {
  private static final Pattern ASCII_WHITESPACE = Pattern.compile("[ \\t\\r\\n\\f\\x0B]+");

  // Only ASCII whitespace is trimmed. "$" would also match before a final U+0085 or
  // U+2028, which name-key v1 keeps; "\z" is the end of the text and nothing else.
  private static final Pattern EDGE_SPACE = Pattern.compile("^ | \\z");

  private NameKey() {}

  public static String normalize(String value) {
    String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
    StringBuilder result = new StringBuilder();
    for (char character : normalized.toCharArray()) {
      result.append(character >= 'A' && character <= 'Z' ? (char) (character + 32) : character);
    }
    // Lowercasing can make a letter composable with the mark after it ("J" plus a caron has
    // no precomposed capital, "j" plus a caron is U+01F0): normalize again so every key is
    // its own key, as cursor validation requires.
    String lowered = Normalizer.normalize(result, Normalizer.Form.NFKC);
    String collapsed = ASCII_WHITESPACE.matcher(lowered).replaceAll(" ");
    return EDGE_SPACE.matcher(collapsed).replaceAll("");
  }
}

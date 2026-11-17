package io.mtgscorer.api.testdata;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.SplittableRandom;
import java.util.UUID;

/** Deterministic identifiers and random streams: the same seed always yields the same dataset. */
public final class Ids {
  private Ids() {}

  /** SplitMix64's finalizer: a well-mixed 64-bit value from any input. */
  static long mix(long value) {
    long z = value + 0x9E3779B97F4A7C15L;
    z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
    z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
    return z ^ (z >>> 31);
  }

  static long mix(long seed, String salt) {
    long value = seed;
    for (byte b : salt.getBytes(StandardCharsets.UTF_8)) value = mix(value ^ b);
    return mix(value);
  }

  /** An independent random stream per purpose, so one generator's size never shifts another's. */
  static SplittableRandom random(long seed, String purpose) {
    return new SplittableRandom(mix(seed, purpose));
  }

  /** A version-4 shaped UUID, unique per (namespace, index) for a given seed. */
  static UUID uuid(long seed, String namespace, long index) {
    long base = mix(seed, namespace);
    long high = mix(base ^ mix(index));
    long low = mix(high ^ base ^ 0x5DEECE66DL);
    high = (high & 0xFFFFFFFFFFFF0FFFL) | 0x0000000000004000L;
    low = (low & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    return new UUID(high, low);
  }

  static String sha256(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}

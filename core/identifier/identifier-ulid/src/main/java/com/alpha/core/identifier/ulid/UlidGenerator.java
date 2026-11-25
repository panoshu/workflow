package com.alpha.core.identifier.ulid;

import java.security.SecureRandom;

/**
 * ULID encoder: 48-bit Unix milliseconds plus 80 cryptographically random bits.
 */
public final class UlidGenerator {
  private static final char[] BASE32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
  private final SecureRandom random;

  public UlidGenerator() {
    this(new SecureRandom());
  }

  UlidGenerator(SecureRandom random) {
    this.random = random;
  }

  public String nextString() {
    long timestamp = System.currentTimeMillis();
    if (timestamp < 0 || timestamp > 0xFFFFFFFFFFFFL) throw new IllegalStateException("ULID timestamp out of range");
    byte[] bytes = new byte[16];
    bytes[0] = (byte) (timestamp >>> 40);
    bytes[1] = (byte) (timestamp >>> 32);
    bytes[2] = (byte) (timestamp >>> 24);
    bytes[3] = (byte) (timestamp >>> 16);
    bytes[4] = (byte) (timestamp >>> 8);
    bytes[5] = (byte) timestamp;
    byte[] entropy = new byte[10];
    random.nextBytes(entropy);
    System.arraycopy(entropy, 0, bytes, 6, 10);
    char[] output = new char[26];
    // ULID is a 128-bit value encoded into 130 bits; the first two bits are zero.
    int bit = -2;
    for (int i = 0; i < output.length; i++) {
      int value = 0;
      for (int j = 0; j < 5; j++, bit++) {
        value <<= 1;
        if (bit >= 0) value |= (bytes[bit >>> 3] >>> (7 - (bit & 7))) & 1;
      }
      output[i] = BASE32[value];
    }
    return new String(output);
  }
}

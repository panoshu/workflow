package com.alpha.core.identifier.uuid;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * RFC 9562 UUIDv7 generator. Time-ordered by millisecond; not a strict global ordering guarantee.
 */
public final class UuidV7Generator {
  private final SecureRandom random;

  public UuidV7Generator() {
    this(new SecureRandom());
  }

  UuidV7Generator(SecureRandom random) {
    this.random = random;
  }

  public String nextString() {
    byte[] bytes = new byte[16];
    random.nextBytes(bytes);
    long timestamp = System.currentTimeMillis();
    bytes[0] = (byte) (timestamp >>> 40);
    bytes[1] = (byte) (timestamp >>> 32);
    bytes[2] = (byte) (timestamp >>> 24);
    bytes[3] = (byte) (timestamp >>> 16);
    bytes[4] = (byte) (timestamp >>> 8);
    bytes[5] = (byte) timestamp;
    bytes[6] = (byte) ((bytes[6] & 0x0F) | 0x70);
    bytes[8] = (byte) ((bytes[8] & 0x3F) | 0x80);
    long msb = 0, lsb = 0;
    for (int i = 0; i < 8; i++) msb = (msb << 8) | (bytes[i] & 0xffL);
    for (int i = 8; i < 16; i++) lsb = (lsb << 8) | (bytes[i] & 0xffL);
    return new UUID(msb, lsb).toString();
  }
}

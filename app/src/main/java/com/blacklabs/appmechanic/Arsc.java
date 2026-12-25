package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** resources.arsc global string-pool reader/editor (labels, file paths, string values). */
final class Arsc {
  private final byte[] src;
  private final int poolOff, poolSize;
  private final boolean utf8;
  final List<String> strings = new ArrayList<>();
  private final Map<Integer, String> replaced = new HashMap<>();

  Arsc(byte[] data) throws IOException {
    src = data;
    ByteBuffer b = wrap(data);
    if (data.length < 12 || (b.getShort(0) & 0xffff) != 0x0002) throw new IOException("Not a resources.arsc");
    int headerSize = b.getShort(2) & 0xffff;
    poolOff = headerSize;
    if ((b.getShort(poolOff) & 0xffff) != 0x0001) throw new IOException("resources.arsc has no global string pool");
    poolSize = b.getInt(poolOff + 4);
    int count = b.getInt(poolOff + 8), flags = b.getInt(poolOff + 16), start = b.getInt(poolOff + 20);
    utf8 = (flags & 256) != 0;
    for (int i = 0; i < count; i++) {
      int p = poolOff + start + b.getInt(poolOff + 28 + i * 4);
      strings.add(readString(b, data, p));
    }
  }

  private static ByteBuffer wrap(byte[] d) { return ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); }

  private String readString(ByteBuffer b, byte[] c, int p) {
    if (!utf8) {
      int n = b.getShort(p) & 0xffff;
      if ((n & 0x8000) != 0) { n = ((n & 0x7fff) << 16) | (b.getShort(p + 2) & 0xffff); p += 2; }
      return new String(c, p + 2, n * 2, StandardCharsets.UTF_16LE);
    }
    int q = p;
    int u = c[q++] & 255; if ((u & 128) != 0) q++;
    int n = c[q++] & 255; if ((n & 128) != 0) n = ((n & 127) << 8) | (c[q++] & 255);
    return new String(c, q, n, StandardCharsets.UTF_8);
  }

  /** Replace every exact occurrence; returns how many pool entries changed. */
  int replaceExact(String from, String to) {
    int n = 0;
    for (int i = 0; i < strings.size(); i++)
      if (strings.get(i).equals(from)) { replaced.put(i, to); n++; }
    return n;
  }

  int replaceIndex(int index, String to) {
    if (index < 0 || index >= strings.size()) return 0;
    replaced.put(index, to);
    return 1;
  }

  boolean changed() { return !replaced.isEmpty(); }

  byte[] build() throws IOException {
    if (replaced.isEmpty()) return src;
    ByteBuffer b = wrap(src);
    int styleCount = b.getInt(poolOff + 12), flags = b.getInt(poolOff + 16);
    if (styleCount > 0) {
      // Fall back to same-length in-place edits only.
      byte[] out = src.clone();
      for (Map.Entry<Integer, String> e : replaced.entrySet()) {
        String from = strings.get(e.getKey());
        if (from.length() != e.getValue().length())
          throw new IOException("Styled resource pool: only same-length text edits supported");
        byte[] f = from.getBytes(utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
        byte[] t = e.getValue().getBytes(utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
        boolean found = false;
        for (int i = poolOff; i <= poolOff + poolSize - f.length; i++) {
          boolean eq = true;
          for (int j = 0; j < f.length; j++) if (out[i + j] != f[j]) { eq = false; break; }
          if (eq) { System.arraycopy(t, 0, out, i, t.length); found = true; }
        }
        if (!found) throw new IOException("Resource string not found: " + from);
      }
      return out;
    }
    // Rebuild the global pool with edited strings; indices stay stable.
    int count = strings.size();
    int newStart = 28 + count * 4;
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    int[] offsets = new int[count];
    for (int i = 0; i < count; i++) {
      offsets[i] = data.size();
      data.write(encode(replaced.containsKey(i) ? replaced.get(i) : strings.get(i)));
    }
    int newPoolSize = (newStart + data.size() + 3) & ~3;
    byte[] pool = new byte[newPoolSize];
    ByteBuffer o = wrap(pool);
    o.putShort(0, (short) 1); o.putShort(2, (short) 28); o.putInt(4, newPoolSize);
    o.putInt(8, count); o.putInt(12, 0); o.putInt(16, flags & ~1); o.putInt(20, newStart); o.putInt(24, 0);
    for (int i = 0; i < count; i++) o.putInt(28 + i * 4, offsets[i]);
    System.arraycopy(data.toByteArray(), 0, pool, newStart, data.size());
    int restOff = poolOff + poolSize;
    byte[] out = new byte[poolOff + newPoolSize + (src.length - restOff)];
    System.arraycopy(src, 0, out, 0, poolOff);
    System.arraycopy(pool, 0, out, poolOff, newPoolSize);
    System.arraycopy(src, restOff, out, poolOff + newPoolSize, src.length - restOff);
    wrap(out).putInt(4, out.length);
    return out;
  }

  private byte[] encode(String s) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (utf8) {
      byte[] u = s.getBytes(StandardCharsets.UTF_8);
      for (int n : new int[]{s.length(), u.length}) {
        if (n > 127) out.write((n >> 8) | 128);
        out.write(n & 255);
      }
      out.write(u); out.write(0);
    } else {
      if (s.length() > 0x7fff) { out.write(0x80 | (s.length() >> 16)); out.write((s.length() >> 8) & 255); }
      out.write(s.length() & 255); out.write((s.length() >> 8) & 255);
      out.write(s.getBytes(StandardCharsets.UTF_16LE)); out.write(new byte[2]);
    }
    return out.toByteArray();
  }
}

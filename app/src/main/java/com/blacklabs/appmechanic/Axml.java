package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Binary AndroidManifest.xml (AXML) parser and editor. Pure Java, unit-testable. */
final class Axml {
  static final int ID_LABEL = 0x01010001, ID_ICON = 0x01010002, ID_NAME = 0x01010003,
      ID_ENABLED = 0x0101000e, ID_DEBUGGABLE = 0x0101000f, ID_EXPORTED = 0x01010010,
      ID_MIN_SDK = 0x0101020c, ID_VERSION_CODE = 0x0101021b, ID_VERSION_NAME = 0x0101021c,
      ID_TARGET_SDK = 0x01010270, ID_ALLOW_BACKUP = 0x01010280,
      ID_CLEARTEXT = 0x010104ec, ID_ROUND_ICON = 0x0101052c;

  static final class Attr {
    int ns, name, raw, type, data, resId;
    String nameStr;
  }
  static final class Element {
    String tag; int chunkIndex; List<Attr> attrs = new ArrayList<>();
    Attr byId(int id) { for (Attr a : attrs) if (a.resId == id) return a; return null; }
    Attr byName(String n) { for (Attr a : attrs) if (n.equals(a.nameStr)) return a; return null; }
  }

  private final byte[] src;
  private final List<byte[]> chunks = new ArrayList<>();      // chunks after file header
  private final List<Integer> chunkTypes = new ArrayList<>();
  final List<String> strings = new ArrayList<>();
  private final List<String> added = new ArrayList<>();
  private int[] resIds = new int[0];
  private boolean utf8;
  private int poolChunk = -1, resMapChunk = -1;
  final List<Element> elements = new ArrayList<>();

  Axml(byte[] data) throws IOException {
    src = data;
    ByteBuffer b = wrap(data);
    if (data.length < 8 || (b.getShort(0) & 0xffff) != 0x0003) throw new IOException("Not a binary AndroidManifest.xml");
    int off = 8;
    while (off + 8 <= data.length) {
      int type = b.getShort(off) & 0xffff;
      int size = b.getInt(off + 4);
      if (size < 8 || off + size > data.length) throw new IOException("Corrupt AXML chunk at " + off);
      chunks.add(Arrays.copyOfRange(data, off, off + size));
      chunkTypes.add(type);
      off += size;
    }
    for (int i = 0; i < chunks.size(); i++) {
      int type = chunkTypes.get(i);
      if (type == 0x0001 && poolChunk < 0) { poolChunk = i; parsePool(chunks.get(i)); }
      else if (type == 0x0180) {
        resMapChunk = i;
        byte[] c = chunks.get(i);
        resIds = new int[(c.length - 8) / 4];
        ByteBuffer cb = wrap(c);
        for (int j = 0; j < resIds.length; j++) resIds[j] = cb.getInt(8 + j * 4);
      }
    }
    if (poolChunk < 0) throw new IOException("AXML has no string pool");
    parseElements();
  }

  private static ByteBuffer wrap(byte[] d) { return ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); }

  private void parsePool(byte[] c) throws IOException {
    ByteBuffer b = wrap(c);
    int count = b.getInt(8), flags = b.getInt(16), start = b.getInt(20);
    utf8 = (flags & 256) != 0;
    for (int i = 0; i < count; i++) {
      int p = start + b.getInt(28 + i * 4);
      strings.add(readString(b, c, p));
    }
  }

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

  private void parseElements() {
    elements.clear();
    for (int i = 0; i < chunks.size(); i++) {
      if (chunkTypes.get(i) != 0x0102) continue;
      byte[] c = chunks.get(i);
      ByteBuffer b = wrap(c);
      Element e = new Element();
      e.chunkIndex = i;
      e.tag = str(b.getInt(20));
      int attrStart = b.getShort(24) & 0xffff, attrSize = b.getShort(26) & 0xffff, count = b.getShort(28) & 0xffff;
      for (int j = 0; j < count; j++) {
        int at = 16 + attrStart + j * attrSize;
        Attr a = new Attr();
        a.ns = b.getInt(at); a.name = b.getInt(at + 4); a.raw = b.getInt(at + 8);
        a.type = c[at + 15] & 255; a.data = b.getInt(at + 16);
        a.nameStr = str(a.name);
        a.resId = a.name >= 0 && a.name < resIds.length ? resIds[a.name] : 0;
        e.attrs.add(a);
      }
      elements.add(e);
    }
  }

  String str(int idx) {
    if (idx < 0) return null;
    if (idx < strings.size()) return strings.get(idx);
    int j = idx - strings.size();
    return j < added.size() ? added.get(j) : null;
  }

  int addString(String s) {
    int i = strings.indexOf(s);
    if (i >= 0) return i;
    i = added.indexOf(s);
    if (i >= 0) return strings.size() + i;
    added.add(s);
    return strings.size() + added.size() - 1;
  }

  /** Decode binary XML (manifest or layout) back to readable text XML. */
  String toXml() {
    StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
    int depth = 0;
    for (int i = 0; i < chunks.size(); i++) {
      int type = chunkTypes.get(i);
      if (type == 0x0102) {
        Element e = null;
        for (Element el : elements) if (el.chunkIndex == i) { e = el; break; }
        if (e == null) continue;
        indent(out, depth);
        out.append('<').append(e.tag);
        if (depth == 0) out.append(" xmlns:android=\"http://schemas.android.com/apk/res/android\"");
        for (Attr a : e.attrs) {
          out.append("\n"); indent(out, depth + 1);
          out.append("android:").append(a.nameStr).append("=\"")
             .append(esc(attrValue(a))).append('"');
        }
        out.append(">\n");
        depth++;
      } else if (type == 0x0103) {
        depth = Math.max(0, depth - 1);
        ByteBuffer b = wrap(chunks.get(i));
        indent(out, depth);
        out.append("</").append(str(b.getInt(20))).append(">\n");
      }
    }
    return out.toString();
  }

  private static void indent(StringBuilder out, int depth) {
    for (int i = 0; i < depth; i++) out.append("    ");
  }

  private static String esc(String v) {
    return v == null ? "" : v.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;");
  }

  String attrValue(Attr a) {
    if (a.raw >= 0) { String r = str(a.raw); if (r != null) return r; }
    switch (a.type) {
      case 0x03: { String r = str(a.data); return r == null ? "" : r; }
      case 0x12: return a.data != 0 ? "true" : "false";
      case 0x10: return String.valueOf(a.data);
      case 0x11: return "0x" + Integer.toHexString(a.data);
      case 0x01: return "@" + String.format("%08x", a.data);
      case 0x02: return "?" + String.format("%08x", a.data);
      case 0x1c: case 0x1d: case 0x1e: case 0x1f:
        return String.format("#%08x", a.data);
      case 0x05: {
        float v = Float.intBitsToFloat((a.data & 0xffffff00));
        String[] units = {"px", "dp", "sp", "pt", "in", "mm"};
        int u = a.data & 0xff;
        return v + (u < units.length ? units[u] : "dp");
      }
      case 0x04: return String.valueOf(Float.intBitsToFloat(a.data));
      default: return String.valueOf(a.data);
    }
  }

  Element first(String tag) {
    for (Element e : elements) if (e.tag.equals(tag)) return e;
    return null;
  }
  List<Element> all(String tag) {
    List<Element> out = new ArrayList<>();
    for (Element e : elements) if (e.tag.equals(tag)) out.add(e);
    return out;
  }

  String attrString(Element e, int resId) {
    if (e == null) return null;
    Attr a = e.byId(resId);
    if (a == null) return null;
    if (a.type == 3) return str(a.data);
    if (a.raw >= 0) return str(a.raw);
    return null;
  }
  Integer attrInt(Element e, int resId) {
    if (e == null) return null;
    Attr a = e.byId(resId);
    return a == null ? null : a.data;
  }

  /** Set (or add) an attribute. type: 3=string(data=string index), 16=int, 18=bool, 1=reference. */
  void setAttr(Element e, String name, int resId, int type, int data) throws IOException {
    Attr a = resId != 0 ? e.byId(resId) : e.byName(name);
    byte[] c = chunks.get(e.chunkIndex);
    ByteBuffer b = wrap(c);
    int attrStart = b.getShort(24) & 0xffff, attrSize = b.getShort(26) & 0xffff, count = b.getShort(28) & 0xffff;
    if (a != null) {
      int idx = e.attrs.indexOf(a);
      int at = 16 + attrStart + idx * attrSize;
      b.putInt(at + 8, type == 3 ? data : -1);
      c[at + 15] = (byte) type;
      b.putInt(at + 16, data);
      a.type = type; a.data = data; a.raw = type == 3 ? data : -1;
      return;
    }
    // Append a new attribute: name string + resource-map entry + bigger chunk.
    int nameIdx = addString(name);
    ensureResId(nameIdx, resId);
    int nsIdx = -1;
    for (Attr x : e.attrs) if (x.ns >= 0) { nsIdx = x.ns; break; }
    byte[] nc = new byte[c.length + attrSize];
    System.arraycopy(c, 0, nc, 0, c.length);
    ByteBuffer nb = wrap(nc);
    nb.putInt(4, nc.length);
    nb.putShort(28, (short) (count + 1));
    int at = 16 + attrStart + count * attrSize;
    nb.putInt(at, resId != 0 ? nsIdx : -1);
    nb.putInt(at + 4, nameIdx);
    nb.putInt(at + 8, type == 3 ? data : -1);
    nb.putShort(at + 12, (short) 8);
    nc[at + 15] = (byte) type;
    nb.putInt(at + 16, data);
    chunks.set(e.chunkIndex, nc);
    parseElements();
  }

  private void ensureResId(int stringIdx, int resId) {
    if (resId == 0) return;
    if (stringIdx < resIds.length && resIds[stringIdx] == resId) return;
    int[] grown = Arrays.copyOf(resIds, Math.max(resIds.length, stringIdx + 1));
    grown[stringIdx] = resId;
    resIds = grown;
    byte[] c = new byte[8 + grown.length * 4];
    ByteBuffer b = wrap(c);
    b.putShort(0, (short) 0x0180); b.putShort(2, (short) 8); b.putInt(4, c.length);
    for (int i = 0; i < grown.length; i++) b.putInt(8 + i * 4, grown[i]);
    if (resMapChunk >= 0) chunks.set(resMapChunk, c);
    else { chunks.add(poolChunk + 1, c); chunkTypes.add(poolChunk + 1, 0x0180); resMapChunk = poolChunk + 1; parseElements(); }
  }

  void setStringAttr(Element e, String name, int resId, String value) throws IOException {
    setAttr(e, name, resId, 3, addString(value));
  }

  /** Remove whole elements (start..matching end, including children) matching tag + android:name. */
  int removeElements(String tag, Set<String> names) {
    Set<Integer> drop = new HashSet<>();
    int removed = 0;
    for (int i = 0; i < chunks.size(); i++) {
      if (chunkTypes.get(i) != 0x0102) continue;
      Element e = null;
      for (Element x : elements) if (x.chunkIndex == i) e = x;
      if (e == null || !e.tag.equals(tag)) continue;
      String n = attrString(e, ID_NAME);
      if (n == null || !names.contains(n)) continue;
      int depth = 0;
      for (int j = i; j < chunks.size(); j++) {
        int t = chunkTypes.get(j);
        if (t == 0x0102) depth++;
        if (t == 0x0102 || t == 0x0103 || t == 0x0104) drop.add(j);
        if (t == 0x0103 && --depth == 0) break;
      }
      removed++;
    }
    if (removed > 0) {
      List<byte[]> nc = new ArrayList<>(); List<Integer> nt = new ArrayList<>();
      for (int i = 0; i < chunks.size(); i++) if (!drop.contains(i)) { nc.add(chunks.get(i)); nt.add(chunkTypes.get(i)); }
      chunks.clear(); chunks.addAll(nc); chunkTypes.clear(); chunkTypes.addAll(nt);
      poolChunk = chunkTypes.indexOf(0x0001); resMapChunk = chunkTypes.indexOf(0x0180);
      parseElements();
    }
    return removed;
  }

  /** Repoint the LAUNCHER category to a different activity by moving the intent-filter. */
  boolean repointLauncher(String activityName) throws IOException {
    // Find current launcher activity element and its intent-filter chunks; move them under target.
    Element target = null;
    for (Element e : elements) if ((e.tag.equals("activity") || e.tag.equals("activity-alias"))
        && activityName.equals(attrString(e, ID_NAME))) target = e;
    if (target == null) return false;
    int filterStart = -1, filterEnd = -1, ownerStart = -1;
    int depth = 0; String owner = null;
    for (int i = 0; i < chunks.size(); i++) {
      int t = chunkTypes.get(i);
      if (t == 0x0102) {
        Element e = null;
        for (Element x : elements) if (x.chunkIndex == i) e = x;
        if (e != null && (e.tag.equals("activity") || e.tag.equals("activity-alias"))) { owner = attrString(e, ID_NAME); ownerStart = i; }
        if (e != null && e.tag.equals("intent-filter")) { filterStart = i; depth = 1; continue; }
        if (filterStart >= 0) depth++;
      } else if (t == 0x0103 && filterStart >= 0 && --depth == 0) {
        // check this filter contains LAUNCHER category
        boolean launcher = false;
        for (int j = filterStart; j <= i; j++) {
          Element e = null;
          for (Element x : elements) if (x.chunkIndex == j) e = x;
          if (e != null && e.tag.equals("category")
              && "android.intent.category.LAUNCHER".equals(attrString(e, ID_NAME))) launcher = true;
        }
        if (launcher) { filterEnd = i; break; }
        filterStart = -1;
      }
    }
    if (filterStart < 0 || filterEnd < 0) return false;
    if (activityName.equals(owner)) return true;
    List<byte[]> moved = new ArrayList<>(chunks.subList(filterStart, filterEnd + 1));
    List<Integer> movedTypes = new ArrayList<>(chunkTypes.subList(filterStart, filterEnd + 1));
    for (int i = filterEnd; i >= filterStart; i--) { chunks.remove(i); chunkTypes.remove(i); }
    poolChunk = chunkTypes.indexOf(0x0001); resMapChunk = chunkTypes.indexOf(0x0180);
    parseElements();
    Element t2 = null;
    for (Element e : elements) if ((e.tag.equals("activity") || e.tag.equals("activity-alias"))
        && activityName.equals(attrString(e, ID_NAME))) t2 = e;
    if (t2 == null) return false;
    // Insert right after target's start chunk; if target was self-closing style (start immediately
    // followed by its end), the filter becomes its child, which is exactly what we want.
    chunks.addAll(t2.chunkIndex + 1, moved);
    chunkTypes.addAll(t2.chunkIndex + 1, movedTypes);
    poolChunk = chunkTypes.indexOf(0x0001); resMapChunk = chunkTypes.indexOf(0x0180);
    parseElements();
    return true;
  }

  private byte[] rebuildPool() throws IOException {
    byte[] c = chunks.get(poolChunk);
    if (added.isEmpty()) return c;
    ByteBuffer b = wrap(c);
    // header: 8=stringCount 12=styleCount 16=flags 20=stringsStart 24=stylesStart 28=offsets
    int count = b.getInt(8), styleCount = b.getInt(12), flags = b.getInt(16), start = b.getInt(20);
    if (styleCount > 0) throw new IOException("Manifest string pool has styles; text edits unsupported for this APK");
    utf8 = (flags & 256) != 0;
    // Original string data region: start .. chunk end (no styles)
    int dataLen = c.length - start;
    ByteArrayOutputStream extra = new ByteArrayOutputStream();
    List<Integer> extraOffsets = new ArrayList<>();
    for (String s : added) {
      extraOffsets.add(dataLen + extra.size());
      extra.write(encode(s));
    }
    int newCount = count + added.size();
    int newStart = 28 + newCount * 4;
    int total = newStart + dataLen + extra.size();
    int padded = (total + 3) & ~3;
    byte[] out = new byte[padded];
    ByteBuffer o = wrap(out);
    o.putShort(0, (short) 1); o.putShort(2, (short) 28); o.putInt(4, padded);
    o.putInt(8, newCount); o.putInt(12, 0); o.putInt(16, flags & ~1); o.putInt(20, newStart); o.putInt(24, 0);
    for (int i = 0; i < count; i++) o.putInt(28 + i * 4, b.getInt(28 + i * 4));
    for (int i = 0; i < extraOffsets.size(); i++) o.putInt(28 + (count + i) * 4, extraOffsets.get(i));
    System.arraycopy(c, start, out, newStart, dataLen);
    System.arraycopy(extra.toByteArray(), 0, out, newStart + dataLen, extra.size());
    return out;
  }

  private byte[] encode(String s) throws IOException {
    if (s.length() > 30000) throw new IOException("Text too long");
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

  byte[] build() throws IOException {
    chunks.set(poolChunk, rebuildPool());
    int total = 8;
    for (byte[] c : chunks) total += c.length;
    byte[] out = new byte[total];
    ByteBuffer o = wrap(out);
    o.putShort(0, (short) 3); o.putShort(2, (short) 8); o.putInt(4, total);
    int off = 8;
    for (byte[] c : chunks) { System.arraycopy(c, 0, out, off, c.length); off += c.length; }
    return out;
  }

  /** Human-readable dump for the inspector / manifest editor. */
  String dump() {
    StringBuilder s = new StringBuilder();
    int depth = 0;
    Map<Integer, Element> byChunk = new HashMap<>();
    for (Element e : elements) byChunk.put(e.chunkIndex, e);
    for (int i = 0; i < chunks.size(); i++) {
      int t = chunkTypes.get(i);
      if (t == 0x0102) {
        Element e = byChunk.get(i);
        s.append("  ".repeat(depth)).append('<').append(e.tag);
        for (Attr a : e.attrs) {
          s.append(' ').append(a.ns >= 0 ? "android:" : "").append(a.nameStr).append("=\"");
          if (a.type == 3) s.append(str(a.data));
          else if (a.type == 18) s.append(a.data != 0);
          else if (a.type == 1) s.append('@').append(Integer.toHexString(a.data));
          else s.append(a.data);
          s.append('"');
        }
        s.append(">\n"); depth++;
      } else if (t == 0x0103) depth = Math.max(0, depth - 1);
    }
    return s.toString();
  }
}

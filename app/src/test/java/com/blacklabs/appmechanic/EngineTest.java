package com.blacklabs.appmechanic;

import static org.junit.Assert.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.Test;

public class EngineTest {

  @Test public void zipAlignAlignsStoredEntries() throws Exception {
    File f = File.createTempFile("align", ".apk");
    try (ZipAlign z = new ZipAlign(f)) {
      z.writeBytes("resources.arsc", ZipEntry.STORED, new byte[1000]);
      z.writeBytes("lib/arm64-v8a/libx.so", ZipEntry.STORED, new byte[5000]);
      z.writeBytes("classes.dex", ZipEntry.DEFLATED, new byte[2000]);
      z.writeBytes("res/mipmap-xxhdpi/ic_launcher.png", ZipEntry.STORED, new byte[123]);
    }
    assertEquals(Collections.emptyList(), ZipAlign.verify(f));
    try (ZipFile z = new ZipFile(f)) {
      assertEquals(4, Collections.list(z.entries()).size());
    }
    f.delete();
  }

  /** Minimal binary manifest: <manifest package versionCode><application label/></manifest> */
  private byte[] manifestFixture() throws Exception {
    List<String> strings = Arrays.asList(
        "manifest", "package", "com.example.old", "versionCode", "versionName", "1.0",
        "application", "label", "Old Name", "uses-permission", "name",
        "android.permission.INTERNET", "android.permission.CAMERA");
    // string pool (utf8)
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    int[] offsets = new int[strings.size()];
    for (int i = 0; i < strings.size(); i++) {
      offsets[i] = data.size();
      byte[] u = strings.get(i).getBytes(StandardCharsets.UTF_8);
      data.write(u.length); data.write(u.length); data.write(u); data.write(0);
    }
    int poolStart = 28 + strings.size() * 4;
    int poolSize = (poolStart + data.size() + 3) & ~3;
    ByteBuffer pool = le(poolSize);
    pool.putShort(0, (short) 1); pool.putShort(2, (short) 28); pool.putInt(4, poolSize);
    pool.putInt(8, strings.size()); pool.putInt(16, 256); pool.putInt(20, poolStart);
    for (int i = 0; i < strings.size(); i++) pool.putInt(28 + i * 4, offsets[i]);
    System.arraycopy(data.toByteArray(), 0, pool.array(), poolStart, data.size());
    // resource map: index -> android attr id
    int[] res = new int[strings.size()];
    res[3] = Axml.ID_VERSION_CODE; res[4] = Axml.ID_VERSION_NAME;
    res[7] = Axml.ID_LABEL; res[10] = Axml.ID_NAME;
    ByteBuffer resMap = le(8 + res.length * 4);
    resMap.putShort(0, (short) 0x0180); resMap.putShort(2, (short) 8); resMap.putInt(4, resMap.capacity());
    for (int i = 0; i < res.length; i++) resMap.putInt(8 + i * 4, res[i]);

    ByteArrayOutputStream chunks = new ByteArrayOutputStream();
    chunks.write(pool.array()); chunks.write(resMap.array());
    chunks.write(startElement(0, new int[][]{{1, 3, 2}, {3, 16, 7}, {4, 3, 5}})); // manifest
    chunks.write(startElement(9, new int[][]{{10, 3, 11}}));                    // uses-permission INTERNET
    chunks.write(endElement(9));
    chunks.write(startElement(9, new int[][]{{10, 3, 12}}));                    // uses-permission CAMERA
    chunks.write(endElement(9));
    chunks.write(startElement(6, new int[][]{{7, 3, 8}}));                      // application label
    chunks.write(endElement(6));
    chunks.write(endElement(0));
    byte[] body = chunks.toByteArray();
    ByteBuffer out = le(8 + body.length);
    out.putShort(0, (short) 3); out.putShort(2, (short) 8); out.putInt(4, out.capacity());
    System.arraycopy(body, 0, out.array(), 8, body.length);
    return out.array();
  }

  private ByteBuffer le(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }

  private byte[] startElement(int nameIdx, int[][] attrs) {
    ByteBuffer b = le(36 + attrs.length * 20);
    b.putShort(0, (short) 0x0102); b.putShort(2, (short) 16); b.putInt(4, b.capacity());
    b.putInt(16, -1); b.putInt(20, nameIdx);
    b.putShort(24, (short) 20); b.putShort(26, (short) 20); b.putShort(28, (short) attrs.length);
    for (int i = 0; i < attrs.length; i++) {
      int at = 36 + i * 20;
      b.putInt(at, 0); b.putInt(at + 4, attrs[i][0]);
      b.putInt(at + 8, attrs[i][1] == 3 ? attrs[i][2] : -1);
      b.putShort(at + 12, (short) 8);
      b.array()[at + 15] = (byte) attrs[i][1];
      b.putInt(at + 16, attrs[i][2]);
    }
    return b.array();
  }
  private byte[] endElement(int nameIdx) {
    ByteBuffer b = le(24);
    b.putShort(0, (short) 0x0103); b.putShort(2, (short) 16); b.putInt(4, 24);
    b.putInt(16, -1); b.putInt(20, nameIdx);
    return b.array();
  }

  @Test public void axmlEditsLabelPackageVersionAndRemovesPermission() throws Exception {
    Axml ax = new Axml(manifestFixture());
    assertEquals("com.example.old", ax.str(ax.first("manifest").byName("package").data));
    ax.setStringAttr(ax.first("application"), "label", Axml.ID_LABEL, "New Shiny Name");
    ax.setStringAttr(ax.first("manifest"), "package", 0, "com.example.new");
    ax.setAttr(ax.first("manifest"), "versionCode", Axml.ID_VERSION_CODE, 16, 42);
    ax.setAttr(ax.first("application"), "debuggable", Axml.ID_DEBUGGABLE, 18, -1);
    assertEquals(1, ax.removeElements("uses-permission",
        new HashSet<>(Collections.singletonList("android.permission.CAMERA"))));
    Axml reparsed = new Axml(ax.build());
    assertEquals("New Shiny Name", reparsed.attrString(reparsed.first("application"), Axml.ID_LABEL));
    assertEquals("com.example.new", reparsed.str(reparsed.first("manifest").byName("package").data));
    assertEquals(Integer.valueOf(42), reparsed.attrInt(reparsed.first("manifest"), Axml.ID_VERSION_CODE));
    assertEquals(Integer.valueOf(-1), reparsed.attrInt(reparsed.first("application"), Axml.ID_DEBUGGABLE));
    assertEquals(1, reparsed.all("uses-permission").size());
    assertTrue(reparsed.dump().contains("New Shiny Name"));
  }
}

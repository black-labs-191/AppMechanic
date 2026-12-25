package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

/** ZIP writer that aligns STORED entry data (4 bytes, 4096 for native .so), like zipalign. */
final class ZipAlign implements Closeable {
  private final CountingOutputStream counting;
  private final ZipOutputStream zip;

  ZipAlign(File out) throws IOException {
    counting = new CountingOutputStream(new BufferedOutputStream(new FileOutputStream(out)));
    zip = new ZipOutputStream(counting);
    zip.setLevel(6);
  }

  void write(String name, int method, long size, long crc, InputStream in) throws IOException {
    ZipEntry e = new ZipEntry(name);
    e.setTime(315532800000L); // 1980-01-01, reproducible
    if (method == ZipEntry.STORED) {
      e.setMethod(ZipEntry.STORED);
      e.setSize(size);
      e.setCompressedSize(size);
      e.setCrc(crc);
      int align = name.endsWith(".so") ? 4096 : 4;
      int nameLen = name.getBytes(StandardCharsets.UTF_8).length;
      long dataAt = counting.count + 30 + nameLen;
      int pad = (int) ((align - (dataAt % align)) % align);
      if (pad > 0 && pad < 4) pad += align;
      if (pad >= 4) {
        byte[] extra = new byte[pad];
        extra[0] = 0x35; extra[1] = (byte) 0xd9;              // Android alignment extra field id 0xd935
        extra[2] = (byte) ((pad - 4) & 255); extra[3] = (byte) ((pad - 4) >> 8);
        e.setExtra(extra);
      }
    } else {
      e.setMethod(ZipEntry.DEFLATED);
    }
    zip.putNextEntry(e);
    byte[] buf = new byte[65536];
    int n;
    while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
    zip.closeEntry();
  }

  void writeBytes(String name, int method, byte[] data) throws IOException {
    CRC32 crc = new CRC32();
    crc.update(data);
    write(name, method, data.length, crc.getValue(), new ByteArrayInputStream(data));
  }

  @Override public void close() throws IOException { zip.close(); }

  static final class CountingOutputStream extends FilterOutputStream {
    long count;
    CountingOutputStream(OutputStream out) { super(out); }
    @Override public void write(int b) throws IOException { out.write(b); count++; }
    @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); count += len; }
  }

  /** Verify alignment of stored entries in a finished APK/ZIP. Returns list of problems. */
  static java.util.List<String> verify(File f) throws IOException {
    java.util.List<String> problems = new java.util.ArrayList<>();
    try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
      byte[] head = new byte[30];
      long pos = 0;
      while (pos + 30 <= raf.length()) {
        raf.seek(pos);
        raf.readFully(head);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != 0x04034b50) break; // reached central directory
        int method = b.getShort(8) & 0xffff;
        long compSize = b.getInt(18) & 0xffffffffL;
        int nameLen = b.getShort(26) & 0xffff, extraLen = b.getShort(28) & 0xffff;
        byte[] nameBytes = new byte[nameLen];
        raf.readFully(nameBytes);
        String name = new String(nameBytes, StandardCharsets.UTF_8);
        long dataAt = pos + 30 + nameLen + extraLen;
        if (method == ZipEntry.STORED) {
          int align = name.endsWith(".so") ? 4096 : 4;
          if (dataAt % align != 0) problems.add(name + " data at " + dataAt + " not " + align + "-aligned");
        }
        pos = dataAt + compSize;
      }
    }
    return problems;
  }
}

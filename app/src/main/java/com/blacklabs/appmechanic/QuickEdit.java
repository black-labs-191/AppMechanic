package com.blacklabs.appmechanic;

import android.app.*;
import android.content.Intent;
import android.security.keystore.*;
import android.widget.*;
import com.android.apksig.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;

final class QuickEdit {
  static void offer(Activity a, File apk, String label, String version, int code) {
    LinearLayout box = new LinearLayout(a);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(48, 16, 48, 0);
    String[] old = {label, version == null ? "" : version, String.valueOf(code)};
    String[] hints = {"App name", "Version name", "Version code"};
    EditText[] in = new EditText[3];
    for (int i = 0; i < 3; i++) {
      in[i] = new EditText(a);
      in[i].setHint(hints[i]);
      in[i].setText(old[i]);
      box.addView(in[i]);
    }
    new AlertDialog.Builder(a).setTitle("Quick Edit").setView(box).setNegativeButton("Close", null)
        .setPositiveButton("Review", (d, w) -> {
          String name = in[0].getText().toString(), ver = in[1].getText().toString(), num = in[2].getText().toString();
          String diff = "Name: " + old[0] + " → " + name + "\nVersion: " + old[1] + " → " + ver + "\nCode: " + old[2] + " → " + num
              + "\n\nThe new APK has a different signature, so the original must be uninstalled first (its data is lost)."
              + "\nOnly continue if you have permission to modify this app.";
          new AlertDialog.Builder(a).setTitle("Apply changes?").setMessage(diff).setNegativeButton("Cancel", null)
              .setPositiveButton("Apply", (d2, w2) -> new Thread(() -> {
                try {
                  build(a, apk, name, ver, Integer.parseInt(num.trim()));
                  a.runOnUiThread(() -> a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                      .addCategory(Intent.CATEGORY_OPENABLE).setType("application/vnd.android.package-archive")
                      .putExtra(Intent.EXTRA_TITLE, "edited.apk"), 3));
                } catch (Exception e) {
                  a.runOnUiThread(() -> Toast.makeText(a, "Failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
              }).start()).show();
        }).show();
  }

  private static void build(Activity a, File apk, String name, String ver, int code) throws Exception {
    File raw = new File(a.getCacheDir(), "raw.apk"), signed = new File(a.getCacheDir(), "signed.apk");
    try (ZipFile z = new ZipFile(apk); ZipOutputStream out = new ZipOutputStream(new FileOutputStream(raw))) {
      for (ZipEntry e : Collections.list(z.entries())) {
        boolean manifest = e.getName().equals("AndroidManifest.xml");
        ZipEntry n = e.getMethod() == ZipEntry.STORED && !manifest ? new ZipEntry(e) : new ZipEntry(e.getName());
        out.putNextEntry(n);
        try (InputStream in = z.getInputStream(e)) {
          if (manifest) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            MainActivity.copy(in, bytes, 8L << 20);
            out.write(patch(bytes.toByteArray(), name, ver, code));
          } else MainActivity.copy(in, out, 1L << 30);
        }
        out.closeEntry();
      }
    }
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (!ks.containsAlias("am")) {
      KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
      g.initialize(new KeyGenParameterSpec.Builder("am", KeyProperties.PURPOSE_SIGN)
          .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
          .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).setKeySize(2048).build());
      g.generateKeyPair();
    }
    ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("am", (PrivateKey) ks.getKey("am", null),
        Collections.singletonList((X509Certificate) ks.getCertificate("am"))).build();
    new ApkSigner.Builder(Collections.singletonList(signer)).setInputApk(raw).setOutputApk(signed).build().sign();
    raw.delete();
    if (!new ApkVerifier.Builder(signed).build().verify().isVerified()) throw new IOException("Signature check failed");
  }

  private static byte[] patch(byte[] d, String label, String ver, int code) throws IOException {
    ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
    int size = b.getInt(12), count = b.getInt(16), flags = b.getInt(24), start = b.getInt(28);
    if (b.getShort(8) != 1 || b.getInt(20) != 0) throw new IOException("Unsupported manifest");
    boolean utf8 = (flags & 256) != 0, labelled = false;
    int[] ids = new int[0];
    int labelType = -1, labelData = 0;
    for (int off = 8 + size; off < d.length; off += b.getInt(off + 4)) {
      int type = b.getShort(off) & 0xffff;
      if (type == 0x180) {
        ids = new int[(b.getInt(off + 4) - 8) / 4];
        for (int i = 0; i < ids.length; i++) ids[i] = b.getInt(off + 8 + i * 4);
      }
      if (type != 0x102) continue;
      String tag = string(b, 8 + start + b.getInt(36 + 4 * b.getInt(off + 20)), utf8);
      for (int i = 0; i < b.getShort(off + 28); i++) {
        int at = off + 16 + b.getShort(off + 24) + i * 20, n = b.getInt(at + 4);
        int id = n < ids.length ? ids[n] : 0;
        if (id == 0x01010001) {
          if (tag.equals("application")) {
            labelType = b.get(at + 15);
            labelData = b.getInt(at + 16);
            setString(b, at, count);
            labelled = true;
          } else if (tag.startsWith("activity") && b.get(at + 15) == labelType && b.getInt(at + 16) == labelData) setString(b, at, count);
        } else if (id == 0x0101021c && tag.equals("manifest")) setString(b, at, count + 1);
        else if (id == 0x0101021b && tag.equals("manifest")) {
          b.putInt(at + 8, -1);
          b.put(at + 15, (byte) 16);
          b.putInt(at + 16, code);
        }
      }
    }
    if (!labelled) throw new IOException("This APK has no app label to change");
    byte[] one = encode(label, utf8), two = encode(ver, utf8);
    int oldData = size - start, data = (oldData + one.length + two.length + 3) & ~3;
    int newStart = 28 + 4 * (count + 2), newSize = newStart + data;
    ByteBuffer o = ByteBuffer.allocate(d.length - size + newSize).order(ByteOrder.LITTLE_ENDIAN);
    o.put(d, 0, 36).put(d, 36, count * 4).putInt(oldData).putInt(oldData + one.length);
    o.put(d, 8 + start, oldData).put(one).put(two);
    o.position(8 + newSize);
    o.put(d, 8 + size, d.length - 8 - size);
    o.putInt(4, o.capacity()).putInt(12, newSize).putInt(16, count + 2).putInt(24, flags & ~1).putInt(28, newStart);
    return o.array();
  }

  private static void setString(ByteBuffer b, int at, int index) {
    b.putInt(at + 8, index);
    b.put(at + 15, (byte) 3);
    b.putInt(at + 16, index);
  }

  private static String string(ByteBuffer b, int p, boolean utf8) {
    if (!utf8) return new String(b.array(), p + 2, b.getShort(p) * 2, StandardCharsets.UTF_16LE);
    p += (b.get(p) & 128) != 0 ? 2 : 1;
    int n = b.get(p++) & 255;
    if ((n & 128) != 0) n = ((n & 127) << 8) | (b.get(p++) & 255);
    return new String(b.array(), p, n, StandardCharsets.UTF_8);
  }

  private static byte[] encode(String s, boolean utf8) throws IOException {
    if (s.length() > 1000) throw new IOException("Text too long");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (utf8) {
      byte[] u = s.getBytes(StandardCharsets.UTF_8);
      for (int n : new int[] {s.length(), u.length}) {
        if (n > 127) out.write((n >> 8) | 128);
        out.write(n & 255);
      }
      out.write(u);
      out.write(0);
    } else {
      out.write(s.length() & 255);
      out.write(s.length() >> 8);
      out.write(s.getBytes(StandardCharsets.UTF_16LE));
      out.write(new byte[2]);
    }
    return out.toByteArray();
  }
}

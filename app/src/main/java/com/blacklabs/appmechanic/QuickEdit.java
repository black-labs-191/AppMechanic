package com.blacklabs.appmechanic;

import android.app.*;
import android.content.Intent;
import android.content.pm.*;
import android.content.res.Resources;
import android.security.keystore.*;
import android.util.TypedValue;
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
    String[] old = {label, version == null ? "" : version, String.valueOf(code), ""};
    String[] hints = {"App name", "Version name", "Version code", "New icon: search your pack (blank = keep)"};
    EditText[] in = new EditText[4];
    for (int i = 0; i < 4; i++) {
      in[i] = new EditText(a);
      in[i].setHint(hints[i]);
      in[i].setText(old[i]);
      box.addView(in[i]);
    }
    new AlertDialog.Builder(a).setTitle("Quick Edit").setView(box).setNegativeButton("Close", null)
        .setPositiveButton("Review", (d, w) -> {
          String name = in[0].getText().toString(), ver = in[1].getText().toString(), num = in[2].getText().toString();
          String query = in[3].getText().toString().trim().toLowerCase(Locale.ROOT);
          String icon = query.isEmpty() ? null : find(a, query);
          if (!query.isEmpty() && icon == null) {
            toast(a, "No icon found. Import a pack in Icon Packs first.");
            return;
          }
          String diff = "Name: " + old[0] + " → " + name + "\nVersion: " + old[1] + " → " + ver + "\nCode: " + old[2] + " → " + num
              + "\nIcon: " + (icon == null ? "unchanged" : icon)
              + "\n\nThe new APK has a different signature, so the original must be uninstalled first (its data is lost)."
              + "\nOnly continue if you have permission to modify this app.";
          new AlertDialog.Builder(a).setTitle("Apply changes?").setMessage(diff).setNegativeButton("Cancel", null)
              .setPositiveButton("Apply", (d2, w2) -> new Thread(() -> {
                try {
                  build(a, apk, name.equals(old[0]) ? null : name, ver.equals(old[1]) ? null : ver,
                      Integer.parseInt(num.trim()), icon);
                  a.runOnUiThread(() -> a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                      .addCategory(Intent.CATEGORY_OPENABLE).setType("application/vnd.android.package-archive")
                      .putExtra(Intent.EXTRA_TITLE, "edited.apk"), 3));
                } catch (Exception e) {
                  a.runOnUiThread(() -> toast(a, "Failed: " + e.getMessage()));
                }
              }).start()).show();
        }).show();
  }

  private static void toast(Activity a, String text) {
    Toast.makeText(a, text, Toast.LENGTH_LONG).show();
  }

  private static String find(Activity a, String query) {
    String partial = null;
    try (ZipFile z = new ZipFile(new File(a.getFilesDir(), "pack.zip"))) {
      for (ZipEntry e : Collections.list(z.entries())) {
        String n = e.getName().substring(e.getName().lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (!n.endsWith(".png")) continue;
        if (n.equals(query + ".png")) return e.getName();
        if (partial == null && n.contains(query)) partial = e.getName();
      }
    } catch (IOException e) {
      return null;
    }
    return partial;
  }

  private static byte[] read(ZipFile z, ZipEntry e) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (InputStream in = z.getInputStream(e)) { MainActivity.copy(in, bytes, 64L << 20); }
    return bytes.toByteArray();
  }

  private static void build(Activity a, File apk, String name, String ver, int code, String icon) throws Exception {
    File raw = new File(a.getCacheDir(), "raw.apk"), signed = new File(a.getCacheDir(), "signed.apk");
    Map<String, String> icons = new HashMap<>();
    byte[] png = null;
    int iconId = 0;
    if (icon != null) {
      PackageManager pm = a.getPackageManager();
      ApplicationInfo info = pm.getPackageArchiveInfo(apk.getPath(), 0).applicationInfo;
      info.sourceDir = info.publicSourceDir = apk.getPath();
      iconId = info.icon;
      if (iconId == 0) throw new IOException("This APK declares no icon");
      Resources res = pm.getResourcesForApplication(info);
      TypedValue v = new TypedValue();
      for (int density : new int[] {120, 160, 213, 240, 320, 480, 640}) {
        res.getValueForDensity(iconId, density, v, true);
        String p = v.string == null ? "" : v.string.toString();
        if (p.startsWith("res/")) icons.put(p, p.endsWith(".xml") ? p.substring(0, p.length() - 4) + ".png" : p);
      }
      if (icons.isEmpty()) throw new IOException("Could not locate the icon files");
      try (ZipFile pack = new ZipFile(new File(a.getFilesDir(), "pack.zip"))) {
        png = read(pack, pack.getEntry(icon));
      }
    }
    try (ZipFile z = new ZipFile(apk); ZipOutputStream out = new ZipOutputStream(new FileOutputStream(raw))) {
      for (ZipEntry e : Collections.list(z.entries())) {
        String file = e.getName();
        byte[] changed = null;
        if (icons.containsKey(file)) {
          file = icons.get(file);
          changed = png;
        } else if (file.equals("AndroidManifest.xml")) {
          changed = patch(read(z, e), name, ver, code, iconId);
        } else if (file.equals("resources.arsc") && icon != null) {
          changed = read(z, e);
          for (Map.Entry<String, String> p : icons.entrySet())
            if (!p.getKey().equals(p.getValue())) rename(changed, p.getKey(), p.getValue());
        }
        ZipEntry n = new ZipEntry(file);
        if (changed == null) {
          if (e.getMethod() == ZipEntry.STORED) n = new ZipEntry(e);
          out.putNextEntry(n);
          try (InputStream in = z.getInputStream(e)) { MainActivity.copy(in, out, 1L << 30); }
        } else {
          if (file.equals("resources.arsc")) {
            CRC32 crc = new CRC32();
            crc.update(changed);
            n.setMethod(ZipEntry.STORED);
            n.setSize(changed.length);
            n.setCrc(crc.getValue());
          }
          out.putNextEntry(n);
          out.write(changed);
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

  private static void rename(byte[] data, String from, String to) throws IOException {
    byte[] f = (from + "\0").getBytes(StandardCharsets.UTF_8), t = (to + "\0").getBytes(StandardCharsets.UTF_8);
    boolean found = false;
    for (int i = 0; i <= data.length - f.length; i++) {
      int j = 0;
      while (j < f.length && data[i + j] == f[j]) j++;
      if (j == f.length) {
        System.arraycopy(t, 0, data, i, t.length);
        found = true;
      }
    }
    if (!found) throw new IOException("Unsupported resource table");
  }

  private static byte[] patch(byte[] d, String label, String ver, int code, int iconId) throws IOException {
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
        if (id == 0x01010001 && label != null) {
          if (tag.equals("application")) {
            labelType = b.get(at + 15);
            labelData = b.getInt(at + 16);
            setString(b, at, count);
            labelled = true;
          } else if (tag.startsWith("activity") && b.get(at + 15) == labelType && b.getInt(at + 16) == labelData) setString(b, at, count);
        } else if (id == 0x0101052c && iconId != 0) {
          b.putInt(at + 8, -1);
          b.put(at + 15, (byte) 1);
          b.putInt(at + 16, iconId);
        } else if (id == 0x0101021c && ver != null && tag.equals("manifest")) setString(b, at, count + 1);
        else if (id == 0x0101021b && tag.equals("manifest")) {
          b.putInt(at + 8, -1);
          b.put(at + 15, (byte) 16);
          b.putInt(at + 16, code);
        }
      }
    }
    if (label != null && !labelled) throw new IOException("This APK has no app label to change");
    byte[] one = encode(label == null ? "" : label, utf8), two = encode(ver == null ? "" : ver, utf8);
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

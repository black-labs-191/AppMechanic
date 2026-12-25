package com.blacklabs.appmechanic;

import android.app.Activity;
import android.util.Base64;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Streaming icon-pack ZIP index/search. Packs live in filesDir/packs/<name>.zip */
final class IconPacks {
  static File dir(Activity a) {
    File d = new File(a.getFilesDir(), "packs");
    if (!d.exists()) d.mkdirs();
    return d;
  }

  static List<File> packs(Activity a) {
    File[] f = dir(a).listFiles((d, n) -> n.endsWith(".zip"));
    List<File> out = new ArrayList<>();
    if (f != null) out.addAll(Arrays.asList(f));
    Collections.sort(out);
    return out;
  }

  static String packName(File f) {
    String n = f.getName();
    return n.endsWith(".zip") ? n.substring(0, n.length() - 4) : n;
  }

  /** Validate + count PNGs without extracting (streaming central directory). */
  static int countPngs(File zip) throws IOException {
    int n = 0;
    try (ZipFile z = new ZipFile(zip)) {
      for (ZipEntry e : Collections.list(z.entries())) {
        String name = e.getName();
        if (name.contains("..")) throw new IOException("Unsafe path in icon pack: " + name);
        if (name.toLowerCase(Locale.ROOT).endsWith(".png")) n++;
      }
    }
    if (n == 0) throw new IOException("No PNG icons found in that ZIP");
    return n;
  }

  static JSONArray search(Activity a, String query, int limit) throws Exception {
    JSONArray out = new JSONArray();
    String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    for (File pack : packs(a)) {
      try (ZipFile z = new ZipFile(pack)) {
        for (ZipEntry e : Collections.list(z.entries())) {
          String base = e.getName().substring(e.getName().lastIndexOf('/') + 1);
          if (!base.toLowerCase(Locale.ROOT).endsWith(".png")) continue;
          String stem = base.substring(0, base.length() - 4);
          if (!q.isEmpty() && !stem.toLowerCase(Locale.ROOT).contains(q)) continue;
          JSONObject o = new JSONObject();
          o.put("name", stem.replace('_', ' '));
          o.put("entry", e.getName());
          o.put("pack", packName(pack));
          out.put(o);
          if (out.length() >= limit) return out;
        }
      }
    }
    return out;
  }

  static byte[] readIcon(Activity a, String pack, String entry) throws IOException {
    for (File f : packs(a)) {
      if (!pack.isEmpty() && !packName(f).equals(pack)) continue;
      try (ZipFile z = new ZipFile(f)) {
        ZipEntry e = z.getEntry(entry);
        if (e != null) return ApkEngine.read(z, e);
      }
    }
    throw new IOException("Icon not found in imported packs: " + entry + " (import the Enix ZIP parts first)");
  }

  static String dataUri(Activity a, String pack, String entry) {
    try {
      return "data:image/png;base64," + Base64.encodeToString(readIcon(a, pack, entry), Base64.NO_WRAP);
    } catch (Exception e) {
      return "";
    }
  }

  static JSONArray packInfo(Activity a) throws Exception {
    JSONArray out = new JSONArray();
    for (File f : packs(a)) {
      JSONObject o = new JSONObject();
      o.put("name", packName(f));
      try { o.put("count", countPngs(f)); } catch (Exception e) { o.put("count", 0); }
      out.put(o);
    }
    return out;
  }
}

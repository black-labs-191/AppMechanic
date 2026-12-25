package com.blacklabs.appmechanic;

import android.app.Activity;
import android.content.pm.*;
import android.content.res.Resources;
import android.graphics.*;
import android.security.keystore.*;
import android.util.TypedValue;
import com.android.apksig.*;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Real APK rebuild pipeline: AXML/ARSC edits, icon injection, zipalign, apksig sign+verify. */
final class ApkEngine {
  interface Progress { void on(int pct, String label); }

  static final class Info {
    String name, pkg, versionName;
    int versionCode, minSdk, targetSdk, iconId, roundIconId;
    List<String> permissions = new ArrayList<>(), components = new ArrayList<>();
    JSONObject toJson() throws Exception {
      JSONObject o = new JSONObject();
      o.put("name", name); o.put("package", pkg); o.put("version", versionName);
      o.put("versionCode", versionCode); o.put("minSdk", minSdk); o.put("targetSdk", targetSdk);
      o.put("permissions", new JSONArray(permissions));
      o.put("components", new JSONArray(components));
      return o;
    }
  }

  static Info info(Activity a, File apk) throws Exception {
    PackageManager pm = a.getPackageManager();
    PackageInfo p = pm.getPackageArchiveInfo(apk.getPath(),
        PackageManager.GET_PERMISSIONS | PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
            | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
    if (p == null) throw new IOException("Not a readable APK");
    p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = apk.getPath();
    Info i = new Info();
    i.name = p.applicationInfo.loadLabel(pm).toString();
    i.pkg = p.packageName;
    i.versionName = p.versionName == null ? "" : p.versionName;
    i.versionCode = (int) p.getLongVersionCode();
    i.minSdk = p.applicationInfo.minSdkVersion;
    i.targetSdk = p.applicationInfo.targetSdkVersion;
    i.iconId = p.applicationInfo.icon;
    try (ZipFile z = new ZipFile(apk)) {
      Axml ax = new Axml(read(z, z.getEntry("AndroidManifest.xml")));
      Axml.Element app = ax.first("application");
      Integer round = ax.attrInt(app, Axml.ID_ROUND_ICON);
      i.roundIconId = round == null ? 0 : round;
      Axml.Element sdk = ax.first("uses-sdk");
      Integer mn = ax.attrInt(sdk, Axml.ID_MIN_SDK), tg = ax.attrInt(sdk, Axml.ID_TARGET_SDK);
      if (mn != null) i.minSdk = mn;
      if (tg != null) i.targetSdk = tg;
    }
    if (p.requestedPermissions != null) i.permissions.addAll(Arrays.asList(p.requestedPermissions));
    if (p.activities != null) for (ActivityInfo x : p.activities) i.components.add("activity " + x.name);
    if (p.services != null) for (ServiceInfo x : p.services) i.components.add("service " + x.name);
    if (p.receivers != null) for (ActivityInfo x : p.receivers) i.components.add("receiver " + x.name);
    if (p.providers != null) for (ProviderInfo x : p.providers) i.components.add("provider " + x.name);
    return i;
  }

  static byte[] readManifest(File apk) throws IOException {
    try (ZipFile z = new ZipFile(apk)) {
      ZipEntry e = z.getEntry("AndroidManifest.xml");
      if (e == null) throw new IOException("No AndroidManifest.xml");
      return read(z, e);
    }
  }

  static byte[] read(ZipFile z, ZipEntry e) throws IOException {
    if (e == null) throw new IOException("Missing ZIP entry");
    if (e.getSize() > 256L << 20) throw new IOException("Entry too large: " + e.getName());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (InputStream in = z.getInputStream(e)) { MainActivity.copy(in, out, 256L << 20); }
    return out.toByteArray();
  }

  static String diff(Info cur, JSONObject cfg) throws Exception {
    StringBuilder s = new StringBuilder();
    cmp(s, "App name", cur.name, cfg.optString("label", cur.name));
    cmp(s, "Package", cur.pkg, cfg.optString("packageName", cur.pkg));
    cmp(s, "Version name", cur.versionName, cfg.optString("versionName", cur.versionName));
    cmp(s, "Version code", String.valueOf(cur.versionCode), cfg.optString("versionCode", String.valueOf(cur.versionCode)));
    cmp(s, "minSdk", String.valueOf(cur.minSdk), cfg.optString("minSdk", String.valueOf(cur.minSdk)));
    cmp(s, "targetSdk", String.valueOf(cur.targetSdk), cfg.optString("targetSdk", String.valueOf(cur.targetSdk)));
    if (cfg.has("debuggable")) s.append("debuggable -> ").append(cfg.optBoolean("debuggable")).append('\n');
    if (cfg.has("allowBackup")) s.append("allowBackup -> ").append(cfg.optBoolean("allowBackup")).append('\n');
    if (cfg.has("cleartext")) s.append("usesCleartextTraffic -> ").append(cfg.optBoolean("cleartext")).append('\n');
    String icon = cfg.optString("iconEntry", "");
    if (!icon.isEmpty()) s.append("Launcher icon -> ").append(icon).append(" (all densities + adaptive)\n");
    JSONArray rp = cfg.optJSONArray("removePermissions");
    if (rp != null) for (int i = 0; i < rp.length(); i++) s.append("Remove permission ").append(rp.getString(i)).append('\n');
    JSONArray rc = cfg.optJSONArray("removeComponents");
    if (rc != null) for (int i = 0; i < rc.length(); i++) s.append("Remove component ").append(rc.getString(i)).append('\n');
    String launcher = cfg.optString("launcherActivity", "");
    if (!launcher.isEmpty()) s.append("Launcher activity -> ").append(launcher).append('\n');
    if (s.length() == 0) s.append("No changes selected.\n");
    s.append("\nThe rebuilt APK is signed with your AppMechanic key, so the original app must be ")
     .append("uninstalled before installing it (its data is lost). A backup of the original APK is kept.");
    return s.toString();
  }
  private static void cmp(StringBuilder s, String k, String a, String b) {
    if (b != null && !b.isEmpty() && !b.equals(a)) s.append(k).append(": ").append(a).append(" -> ").append(b).append('\n');
  }

  /** Apply config to apk, write signed result to out. Returns summary. */
  static String apply(Activity a, File apk, File out, JSONObject cfg, Progress progress) throws Exception {
    if (!cfg.optBoolean("authorized")) throw new IOException("Authorization confirmation is required");
    Info cur = info(a, apk);
    progress.on(5, "Reading manifest");
    Map<String, byte[]> replaced = new HashMap<>();
    Map<String, String> renamed = new LinkedHashMap<>();   // old entry -> new entry
    Set<String> dropped = new HashSet<>();

    try (ZipFile z = new ZipFile(apk)) {
      Axml ax = new Axml(read(z, z.getEntry("AndroidManifest.xml")));
      Axml.Element manifest = ax.first("manifest");
      Axml.Element app = ax.first("application");
      if (manifest == null || app == null) throw new IOException("Manifest has no <manifest>/<application>");

      String label = cfg.optString("label", "");
      if (!label.isEmpty() && !label.equals(cur.name)) {
        ax.setStringAttr(app, "label", Axml.ID_LABEL, label);
        // Activities that pointed at the same label resource get the literal too.
        for (Axml.Element e : ax.all("activity")) {
          Axml.Attr at = e.byId(Axml.ID_LABEL);
          if (at != null && at.type == 1) ax.setStringAttr(e, "label", Axml.ID_LABEL, label);
        }
      }
      String pkg = cfg.optString("packageName", "");
      if (!pkg.isEmpty() && !pkg.equals(cur.pkg)) {
        if (!pkg.matches("[a-zA-Z][\\w]*(\\.[a-zA-Z][\\w]*)+")) throw new IOException("Invalid package name: " + pkg);
        ax.setStringAttr(manifest, "package", 0, pkg);
        // Provider authorities and custom permissions that embed the old package follow it.
        for (Axml.Element e : ax.elements) {
          for (Axml.Attr at : new ArrayList<>(e.attrs)) {
            if (at.type == 3) {
              String v = ax.str(at.data);
              if (v != null && (v.equals(cur.pkg) || v.startsWith(cur.pkg + ".")))
                ax.setAttr(e, at.nameStr, at.resId, 3, ax.addString(pkg + v.substring(cur.pkg.length())));
            }
          }
        }
      }
      String ver = cfg.optString("versionName", "");
      if (!ver.isEmpty() && !ver.equals(cur.versionName))
        ax.setStringAttr(manifest, "versionName", Axml.ID_VERSION_NAME, ver);
      String code = cfg.optString("versionCode", "");
      if (!code.isEmpty() && Integer.parseInt(code) != cur.versionCode)
        ax.setAttr(manifest, "versionCode", Axml.ID_VERSION_CODE, 16, Integer.parseInt(code));
      Axml.Element sdk = ax.first("uses-sdk");
      String mn = cfg.optString("minSdk", ""), tg = cfg.optString("targetSdk", "");
      if ((!mn.isEmpty() || !tg.isEmpty()) && sdk == null) throw new IOException("APK has no <uses-sdk> to edit");
      if (!mn.isEmpty()) ax.setAttr(sdk, "minSdkVersion", Axml.ID_MIN_SDK, 16, Integer.parseInt(mn));
      if (!tg.isEmpty()) ax.setAttr(sdk, "targetSdkVersion", Axml.ID_TARGET_SDK, 16, Integer.parseInt(tg));
      if (cfg.has("debuggable")) ax.setAttr(app, "debuggable", Axml.ID_DEBUGGABLE, 18, cfg.optBoolean("debuggable") ? -1 : 0);
      if (cfg.has("allowBackup")) ax.setAttr(app, "allowBackup", Axml.ID_ALLOW_BACKUP, 18, cfg.optBoolean("allowBackup") ? -1 : 0);
      if (cfg.has("cleartext")) ax.setAttr(app, "usesCleartextTraffic", Axml.ID_CLEARTEXT, 18, cfg.optBoolean("cleartext") ? -1 : 0);

      JSONArray rp = cfg.optJSONArray("removePermissions");
      if (rp != null && rp.length() > 0) {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < rp.length(); i++) names.add(rp.getString(i));
        int n = ax.removeElements("uses-permission", names) + ax.removeElements("uses-permission-sdk-23", names);
        if (n == 0) throw new IOException("None of those permissions were found in the manifest");
      }
      JSONArray rc = cfg.optJSONArray("removeComponents");
      if (rc != null && rc.length() > 0) {
        Map<String, Set<String>> byTag = new HashMap<>();
        for (int i = 0; i < rc.length(); i++) {
          String item = rc.getString(i).trim();
          int sp = item.indexOf(' ');
          String tag = sp > 0 ? item.substring(0, sp) : "activity";
          String name = sp > 0 ? item.substring(sp + 1).trim() : item;
          byTag.computeIfAbsent(tag, k -> new HashSet<>()).add(name);
        }
        int n = 0;
        for (Map.Entry<String, Set<String>> e : byTag.entrySet()) n += ax.removeElements(e.getKey(), e.getValue());
        if (n == 0) throw new IOException("None of those components were found in the manifest");
      }
      String launcher = cfg.optString("launcherActivity", "");
      if (!launcher.isEmpty() && !ax.repointLauncher(launcher))
        throw new IOException("Could not repoint launcher to " + launcher);

      // Icon injection
      String iconEntry = cfg.optString("iconEntry", "");
      if (!iconEntry.isEmpty()) {
        progress.on(25, "Injecting icon");
        byte[] png = IconPacks.readIcon(a, cfg.optString("iconPack", ""), iconEntry);
        injectIcon(a, apk, cur, z, png, replaced, renamed);
        if (cur.iconId != 0) ax.setAttr(app, "icon", Axml.ID_ICON, 1, cur.iconId);
        if (cur.roundIconId != 0) ax.setAttr(app, "roundIcon", Axml.ID_ROUND_ICON, 1, cur.roundIconId);
      }
      replaced.put("AndroidManifest.xml", ax.build());

      // resources.arsc: follow entry renames (adaptive .xml -> .png etc.)
      ZipEntry arscEntry = z.getEntry("resources.arsc");
      if (arscEntry != null && !renamed.isEmpty()) {
        Arsc arsc = new Arsc(read(z, arscEntry));
        for (Map.Entry<String, String> e : renamed.entrySet()) arsc.replaceExact(e.getKey(), e.getValue());
        if (arsc.changed()) replaced.put("resources.arsc", arsc.build());
      }

      // DEX return-value patches requested through recipes (own-app debugging aid)
      JSONArray dex = cfg.optJSONArray("dexPatches");
      if (dex != null && dex.length() > 0) {
        progress.on(45, "Patching DEX");
        for (int i = 0; i < dex.length(); i++) {
          JSONObject d = dex.getJSONObject(i);
          DexTools.patchReturn(z, replaced, d.getString("cls"), d.getString("method"),
              d.optString("ret", "Z"), d.optString("value", "true"));
        }
      }

      progress.on(60, "Repacking + zipalign");
      File raw = new File(a.getCacheDir(), "raw-" + System.nanoTime() + ".apk");
      try {
        try (ZipAlign out2 = new ZipAlign(raw)) {
          Set<String> written = new HashSet<>();
          for (ZipEntry e : Collections.list(z.entries())) {
            String name = e.getName();
            if (name.startsWith("META-INF/") && (name.endsWith(".SF") || name.endsWith(".RSA")
                || name.endsWith(".DSA") || name.endsWith(".EC") || name.equals("META-INF/MANIFEST.MF"))) continue;
            if (dropped.contains(name)) continue;
            String target = renamed.getOrDefault(name, name);
            if (!written.add(target)) continue;
            byte[] changed = replaced.get(name);
            if (changed != null) {
              int method = (target.equals("resources.arsc") || target.endsWith(".png") || target.endsWith(".so"))
                  ? ZipEntry.STORED : ZipEntry.DEFLATED;
              out2.writeBytes(target, method, changed);
            } else if (e.isDirectory()) {
              continue;
            } else {
              int method = e.getMethod() == ZipEntry.STORED ? ZipEntry.STORED : ZipEntry.DEFLATED;
              try (InputStream in = z.getInputStream(e)) {
                out2.write(target, method, e.getSize(), e.getCrc(), in);
              }
            }
          }
          // Brand-new entries (e.g. added adaptive foreground) not present in the original
          for (Map.Entry<String, byte[]> e : replaced.entrySet()) {
            if (z.getEntry(e.getKey()) == null && written.add(e.getKey()))
              out2.writeBytes(e.getKey(), e.getKey().endsWith(".png") ? ZipEntry.STORED : ZipEntry.DEFLATED, e.getValue());
          }
        }
        List<String> alignProblems = ZipAlign.verify(raw);
        if (!alignProblems.isEmpty()) throw new IOException("Zipalign check failed: " + alignProblems.get(0));
        progress.on(80, "Signing");
        sign(a, raw, out);
      } finally {
        raw.delete();
      }
    }
    progress.on(95, "Verifying signature");
    ApkVerifier.Result r = new ApkVerifier.Builder(out).build().verify();
    if (!r.isVerified()) {
      StringBuilder sb = new StringBuilder("Signature verification failed");
      for (ApkVerifier.IssueWithParams e : r.getErrors()) sb.append(": ").append(e.getIssue());
      throw new IOException(sb.toString());
    }
    Info after = info(a, out);
    progress.on(100, "Done");
    return "Built " + after.name + " (" + after.pkg + " " + after.versionName + " #" + after.versionCode
        + "), zipaligned, signed v" + (r.isVerifiedUsingV3Scheme() ? "3" : r.isVerifiedUsingV2Scheme() ? "2" : "1")
        + " and verified. Export or install it from Tools.";
  }

  private static void injectIcon(Activity a, File apk, Info cur, ZipFile z, byte[] png,
      Map<String, byte[]> replaced, Map<String, String> renamed) throws Exception {
    if (cur.iconId == 0 && cur.roundIconId == 0) throw new IOException("This APK declares no launcher icon");
    Bitmap src = BitmapFactory.decodeByteArray(png, 0, png.length);
    if (src == null) throw new IOException("Chosen icon is not a readable PNG");
    Set<String> paths = new LinkedHashSet<>();
    PackageManager pm = a.getPackageManager();
    ApplicationInfo ai = pm.getPackageArchiveInfo(apk.getPath(), 0).applicationInfo;
    ai.sourceDir = ai.publicSourceDir = apk.getPath();
    Resources res = pm.getResourcesForApplication(ai);
    TypedValue v = new TypedValue();
    for (int id : new int[]{cur.iconId, cur.roundIconId}) {
      if (id == 0) continue;
      for (int density : new int[]{120, 160, 213, 240, 320, 480, 640}) {
        try {
          res.getValueForDensity(id, density, v, true);
          if (v.string != null && v.string.toString().startsWith("res/")) paths.add(v.string.toString());
        } catch (Exception ignored) { }
      }
    }
    // Also catch conventional launcher icon files the resource table may reference indirectly.
    for (ZipEntry e : Collections.list(z.entries())) {
      String n = e.getName();
      if (n.matches("res/(mipmap|drawable)[^/]*/ic_launcher(_round|_foreground|_background|_monochrome)?\\.(png|webp|xml)"))
        paths.add(n);
    }
    if (paths.isEmpty()) throw new IOException("Could not locate the icon files inside this APK");
    for (String path : paths) {
      if (path.endsWith(".xml")) {
        // Adaptive icon: point the resource at a real PNG instead (same-length rename in arsc).
        String pngPath = path.substring(0, path.length() - 4) + ".png";
        renamed.put(path, pngPath);
        replaced.put(path, scalePng(src, 432));
      } else {
        replaced.put(path, scalePng(src, sizeFor(path)));
      }
    }
  }

  private static int sizeFor(String path) {
    if (path.contains("ldpi")) return 36;
    if (path.contains("mdpi")) return 48;
    if (path.contains("hdpi")) return 72;
    if (path.contains("xhdpi") && !path.contains("xxhdpi") && !path.contains("xxxhdpi")) return 96;
    if (path.contains("xxhdpi") && !path.contains("xxxhdpi")) return 144;
    if (path.contains("xxxhdpi")) return 192;
    return 192;
  }

  private static byte[] scalePng(Bitmap src, int size) throws IOException {
    Bitmap scaled = Bitmap.createScaledBitmap(src, size, size, true);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Could not encode icon PNG");
    return out.toByteArray();
  }

  static void sign(Activity a, File in, File out) throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (!ks.containsAlias("appmechanic")) {
      KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
      g.initialize(new KeyGenParameterSpec.Builder("appmechanic", KeyProperties.PURPOSE_SIGN)
          .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
          .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
          .setKeySize(2048)
          .setCertificateSubject(new javax.security.auth.x500.X500Principal("CN=Black Labs Tech, O=AppMechanic"))
          .build());
      g.generateKeyPair();
    }
    ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("appmechanic",
        (PrivateKey) ks.getKey("appmechanic", null),
        Collections.singletonList((X509Certificate) ks.getCertificate("appmechanic"))).build();
    new ApkSigner.Builder(Collections.singletonList(signer))
        .setInputApk(in).setOutputApk(out)
        .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true)
        .build().sign();
  }

  /** Inspector report. */
  static String inspect(Activity a, File apk) throws Exception {
    Info i = info(a, apk);
    StringBuilder s = new StringBuilder();
    s.append(i.name).append("\nPackage: ").append(i.pkg)
     .append("\nVersion: ").append(i.versionName).append(" (#").append(i.versionCode).append(")")
     .append("\nSDK: min ").append(i.minSdk).append(" / target ").append(i.targetSdk)
     .append("\nSize: ").append(apk.length() / 1024).append(" KB\n");
    try (ZipFile z = new ZipFile(apk)) {
      int dex = 0, libs = 0, entries = 0;
      long uncompressed = 0;
      List<String> anomalies = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (ZipEntry e : Collections.list(z.entries())) {
        entries++;
        uncompressed += Math.max(0, e.getSize());
        if (e.getName().matches("classes\\d*\\.dex")) dex++;
        if (e.getName().startsWith("lib/") && e.getName().endsWith(".so")) libs++;
        if (!seen.add(e.getName())) anomalies.add("duplicate entry " + e.getName());
        if (e.getName().contains("..")) anomalies.add("path traversal entry " + e.getName());
        if (e.getSize() > 0 && e.getCompressedSize() > 0 && e.getSize() / Math.max(1, e.getCompressedSize()) > 200)
          anomalies.add("extreme compression ratio " + e.getName());
      }
      s.append("ZIP entries: ").append(entries).append(" (").append(uncompressed / 1024).append(" KB uncompressed)")
       .append("\nDEX files: ").append(dex).append("  Native libs: ").append(libs).append('\n');
      if (!anomalies.isEmpty()) s.append("Anomalies: ").append(String.join("; ", anomalies)).append('\n');
      ApkVerifier.Result r = new ApkVerifier.Builder(apk).build().verify();
      s.append("Signature: ").append(r.isVerified()
          ? "verified (v1=" + r.isVerifiedUsingV1Scheme() + " v2=" + r.isVerifiedUsingV2Scheme() + " v3=" + r.isVerifiedUsingV3Scheme() + ")"
          : "NOT verified").append('\n');
      for (ApkVerifier.Result.V1SchemeSignerInfo signer : r.getV1SchemeSigners())
        s.append("Signer: ").append(signer.getCertificate().getSubjectX500Principal()).append('\n');
      s.append("\nPermissions (").append(i.permissions.size()).append("):\n");
      for (String p : i.permissions) s.append("  ").append(p).append('\n');
      s.append("\nComponents (").append(i.components.size()).append("):\n");
      for (String c : i.components) s.append("  ").append(c).append('\n');
      s.append("\nAndroidManifest.xml:\n");
      s.append(new Axml(read(z, z.getEntry("AndroidManifest.xml"))).dump());
    }
    return s.toString();
  }
}

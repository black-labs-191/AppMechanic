package com.blacklabs.appmechanic;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Bundle;
import android.security.keystore.*;
import android.webkit.*;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.KeySpec;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

public class MainActivity extends Activity {
  private WebView web;
  private static final int PICK_PACK = 1, PICK_APK = 2, EXPORT_SIGNED = 3, EXPORT_BACKUP = 4, PICK_BACKUP = 5, PICK_PROJECT = 6;
  private String pendingBackupPassword = "";

  private File currentApk() { return new File(getFilesDir(), "current.apk"); }
  private File originalApk() { return new File(getFilesDir(), "original.apk"); }
  private File signedApk() { return new File(getFilesDir(), "signed.apk"); }

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    web = new WebView(this);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(true);
    web.setWebChromeClient(new WebChromeClient());
    web.setWebViewClient(new WebViewClient());
    web.addJavascriptInterface(this, "Native");
    ensureBundledPacks();
    web.loadUrl("file:///android_asset/index.html");
    setContentView(web);
  }

  @Override public void onBackPressed() {
    web.evaluateJavascript("window.__back && window.__back()", null);
  }

  private void send(String fn, Object data) {
    runOnUiThread(() -> web.evaluateJavascript(fn + "(" + data + ")", null));
  }
  private void fail(Exception e) {
    send("fail", JSONObject.quote(e.getMessage() == null ? e.toString() : e.getMessage()));
  }
  private void result(String text) { send("showResult", JSONObject.quote(text)); }
  private void progress(int pct, String label) { send("progress", pct + "," + JSONObject.quote(label)); }

  private void history(String entry) {
    SharedPreferences p = getSharedPreferences("am", MODE_PRIVATE);
    try {
      JSONArray h = new JSONArray(p.getString("history", "[]"));
      JSONArray out = new JSONArray();
      out.put(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()) + "  " + entry);
      for (int i = 0; i < Math.min(h.length(), 49); i++) out.put(h.get(i));
      p.edit().putString("history", out.toString()).apply();
    } catch (Exception ignored) { }
  }

  @JavascriptInterface public String state() {
    try {
      JSONObject o = new JSONObject();
      JSONArray packs = IconPacks.packInfo(this);
      int icons = 0;
      for (int i = 0; i < packs.length(); i++) icons += packs.getJSONObject(i).optInt("count");
      JSONArray projects = listProjects();
      SharedPreferences p = getSharedPreferences("am", MODE_PRIVATE);
      JSONObject counts = new JSONObject();
      counts.put("apks", currentApk().exists() ? 1 : 0);
      counts.put("projects", projects.length());
      counts.put("patches", p.getInt("patchCount", 0));
      counts.put("icons", icons);
      counts.put("backups", backupDir().list() == null ? 0 : backupDir().list().length);
      counts.put("builds", p.getInt("buildCount", 0));
      o.put("counts", counts);
      o.put("packs", packs);
      o.put("projects", projects);
      o.put("history", new JSONArray(p.getString("history", "[]")));
      JSONObject build = new JSONObject();
      build.put("version", BuildConfig.VERSION_NAME);
      build.put("branch", BuildConfig.BUILD_BRANCH);
      build.put("sha", BuildConfig.BUILD_SHA);
      build.put("time", BuildConfig.BUILD_TIME);
      o.put("build", build);
      o.put("hasSigned", signedApk().exists());
      o.put("firebaseConfigured",
          getResources().getIdentifier("google_app_id", "string", getPackageName()) != 0);
      if (currentApk().exists()) {
        try { o.put("currentApk", ApkEngine.info(this, currentApk()).toJson()); }
        catch (Exception e) { o.put("currentApk", JSONObject.NULL); }
      } else o.put("currentApk", JSONObject.NULL);
      return o.toString();
    } catch (Exception e) {
      return "{\"counts\":{},\"packs\":[],\"projects\":[],\"history\":[],\"build\":{},\"currentApk\":null}";
    }
  }


  private String appIconDataUri(android.graphics.drawable.Drawable d) {
    try {
      int size = 96;
      android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
          size, size, android.graphics.Bitmap.Config.ARGB_8888);
      android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
      d.setBounds(0, 0, size, size);
      d.draw(canvas);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
      return "data:image/png;base64,"
          + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP);
    } catch (Exception e) { return ""; }
  }

  /** Extract icon packs bundled in assets/packs (e.g. Enix) on first launch. */
  private void ensureBundledPacks() {
    new Thread(() -> {
      try {
        String[] names = getAssets().list("packs");
        if (names == null) return;
        for (String name : names) {
          if (!name.endsWith(".zip")) continue;
          File dest = new File(IconPacks.dir(this), name);
          if (dest.exists() && dest.length() > 0) continue;
          try (InputStream in = getAssets().open("packs/" + name);
               OutputStream out = new FileOutputStream(dest)) { copy(in, out, 512L << 20); }
        }
        send("refreshState", "");
      } catch (Exception ignored) { }
    }).start();
  }

  @JavascriptInterface public void apps() {
    new Thread(() -> {
      try {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
          if (!seen.add(r.activityInfo.packageName)) continue;
          PackageInfo p = pm.getPackageInfo(r.activityInfo.packageName, 0);
          JSONObject o = new JSONObject();
          o.put("name", r.loadLabel(pm).toString());
          o.put("pkg", p.packageName);
          o.put("icon", appIconDataUri(r.loadIcon(pm)));
          o.put("sub", p.packageName + " - " + p.versionName + " - target "
              + p.applicationInfo.targetSdkVersion
              + ((p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? " - system" : ""));
          out.put(o);
        }
        send("showApps", out);
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void openInstalled(String pkg) {
    new Thread(() -> {
      try {
        ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
        copyFile(new File(ai.sourceDir), currentApk());
        copyFile(new File(ai.sourceDir), originalApk());
        signedApk().delete();
        history("Opened installed app " + pkg);
        send("showApk", ApkEngine.info(this, currentApk()).toJson());
        send("refreshState", "");
      } catch (Exception e) { fail(e); }
    }).start();
  }

  private void pick(int code, String type) {
    runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType(type), code));
  }
  @JavascriptInterface public void pickPack() { pick(PICK_PACK, "application/zip"); }
  @JavascriptInterface public void pickApk() { pick(PICK_APK, "*/*"); }
  @JavascriptInterface public void pickProject() { pick(PICK_PROJECT, "*/*"); }

  @JavascriptInterface public void exportSigned() {
    if (!signedApk().exists()) { fail(new IOException("No signed APK yet - apply a Quick Edit first")); return; }
    runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("application/vnd.android.package-archive")
        .putExtra(Intent.EXTRA_TITLE, "AppMechanic-edited.apk"), EXPORT_SIGNED));
  }

  @JavascriptInterface public void installSigned() {
    if (!signedApk().exists()) { fail(new IOException("No signed APK yet - apply a Quick Edit first")); return; }
    try {
      Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", signedApk());
      startActivity(new Intent(Intent.ACTION_VIEW)
          .setDataAndType(uri, "application/vnd.android.package-archive")
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (Exception e) { fail(e); }
  }

  @Override protected void onActivityResult(int code, int resultCode, Intent data) {
    if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
    Uri uri = data.getData();
    new Thread(() -> {
      try {
        if (code == EXPORT_SIGNED) {
          try (InputStream in = new FileInputStream(signedApk());
               OutputStream out = getContentResolver().openOutputStream(uri)) { copy(in, out, 1L << 30); }
          history("Exported signed APK");
          result("Signed APK saved.");
        } else if (code == EXPORT_BACKUP) {
          File latest = latestBackup();
          if (latest == null) throw new IOException("No backup to export");
          try (InputStream in = new FileInputStream(latest);
               OutputStream out = getContentResolver().openOutputStream(uri)) { copy(in, out, 1L << 30); }
          result("Encrypted backup exported.");
        } else if (code == PICK_PACK) {
          String name = displayName(uri);
          if (name == null || name.isEmpty()) name = "icon-pack";
          name = name.replaceAll("(?i)\\.zip$", "").replaceAll("[^A-Za-z0-9._-]", "_");
          File dest = new File(IconPacks.dir(this), name + ".zip");
          try (InputStream in = getContentResolver().openInputStream(uri);
               OutputStream out = new FileOutputStream(dest)) { copy(in, out, 512L << 20); }
          int count = IconPacks.countPngs(dest);
          history("Imported icon pack " + name + " (" + count + " icons)");
          result("Imported " + name + ": " + count + " icons indexed. Search e.g. Facebook in Icon Packs.");
          send("refreshState", "");
        } else if (code == PICK_APK || code == PICK_PROJECT) {
          String name = displayName(uri);
          if (name != null && name.toLowerCase(Locale.ROOT).matches(".*\\.(apks|xapk|apkm)$"))
            throw new IOException("Split bundles (" + name + ") are not supported yet - import a single .apk");
          try (InputStream in = getContentResolver().openInputStream(uri);
               OutputStream out = new FileOutputStream(currentApk())) { copy(in, out, 1L << 30); }
          ApkEngine.Info info = ApkEngine.info(this, currentApk());
          copyFile(currentApk(), originalApk());
          signedApk().delete();
          history("Imported APK " + info.name + " (" + info.pkg + ")");
          send("showApk", info.toJson());
          send("refreshState", "");
        } else if (code == PICK_BACKUP) {
          File tmp = new File(getCacheDir(), "restore.bin");
          try (InputStream in = getContentResolver().openInputStream(uri);
               OutputStream out = new FileOutputStream(tmp)) { copy(in, out, 1L << 30); }
          restoreBackup(tmp, pendingBackupPassword);
          history("Restored encrypted backup");
          result("Backup restored.");
          send("refreshState", "");
        }
      } catch (Exception e) { fail(e); }
    }).start();
  }

  private String displayName(Uri uri) {
    try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
      if (c != null && c.moveToFirst()) {
        int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
        if (i >= 0) return c.getString(i);
      }
    } catch (Exception ignored) { }
    return null;
  }

  @JavascriptInterface public void icons(String query) {
    new Thread(() -> {
      try { send("showIcons", IconPacks.search(this, query, 60)); }
      catch (Exception e) { fail(e); }
    }).start();
  }
  @JavascriptInterface public String iconData(String pack, String entry) {
    return IconPacks.dataUri(this, pack, entry);
  }
  @JavascriptInterface public String icon(String entry) { return IconPacks.dataUri(this, "", entry); }

  @JavascriptInterface public String previewDiff(String configJson) {
    try {
      if (!currentApk().exists()) return "Import an APK or open an installed app first.";
      return ApkEngine.diff(ApkEngine.info(this, currentApk()), new JSONObject(configJson));
    } catch (Exception e) { return "Could not build diff: " + e.getMessage(); }
  }

  @JavascriptInterface public void applyEdit(String configJson) {
    new Thread(() -> {
      try {
        if (!currentApk().exists()) throw new IOException("Import an APK first");
        JSONObject cfg = new JSONObject(configJson);
        File snapshot = new File(getFilesDir(), "snapshot.apk");
        copyFile(currentApk(), snapshot);
        try {
          String summary = ApkEngine.apply(this, currentApk(), signedApk(), cfg, this::progress);
          SharedPreferences p = getSharedPreferences("am", MODE_PRIVATE);
          p.edit().putInt("buildCount", p.getInt("buildCount", 0) + 1)
              .putInt("patchCount", p.getInt("patchCount", 0) + 1).apply();
          history("Built signed APK: " + summary);
          result(summary);
          send("refreshState", "");
        } catch (Exception e) {
          copyFile(snapshot, currentApk());
          throw e;
        } finally { snapshot.delete(); }
      } catch (Exception e) { fail(e); }
    }).start();
  }


  /** List binary layout XML files inside the current APK. */
  @JavascriptInterface public void layouts() {
    new Thread(() -> { try {
      if (!currentApk().exists()) throw new IOException("Import an APK first");
      JSONArray arr = new JSONArray();
      try (ZipFile z = new ZipFile(currentApk())) {
        Enumeration<? extends ZipEntry> en = z.entries();
        while (en.hasMoreElements()) {
          String n = en.nextElement().getName();
          if (n.startsWith("res/layout") && n.endsWith(".xml")) arr.put(n);
        }
      }
      send("showLayouts", arr.toString());
      } catch (Exception e) { fail(e); }
    }).start();
  }

  /** Decode one binary layout from the current APK to text XML. */
  @JavascriptInterface public void layoutXml(String entry) {
    new Thread(() -> { try {
      if (!currentApk().exists()) throw new IOException("Import an APK first");
      try (ZipFile z = new ZipFile(currentApk())) {
        ZipEntry e = z.getEntry(entry);
        if (e == null) throw new IOException("Layout not found: " + entry);
        byte[] data;
        try (InputStream in = z.getInputStream(e)) { data = in.readAllBytes(); }
        if (data.length > 0 && data[0] == '<') {
          send("showLayoutXml", new String(data, java.nio.charset.StandardCharsets.UTF_8));
        } else {
          send("showLayoutXml", new Axml(data).toXml());
        }
      }
      } catch (Exception e) { fail(e); }
    }).start();
  }

  /** Auto-scan current APK and list legitimate one-click operations found. */
  @JavascriptInterface public void autoScan() {
    new Thread(() -> { try {
      if (!currentApk().exists()) throw new IOException("Import an APK first");
      JSONArray ops = new JSONArray();
      Axml ax = new Axml(ApkEngine.readManifest(currentApk()));
      for (Axml.Element e : ax.elements) {
        Axml.Attr name = e.byId(Axml.ID_NAME);
        String n = name == null ? "" : ax.str(name.raw >= 0 ? name.raw : name.data);
        if (n == null) n = "";
        if (e.tag.equals("uses-permission")) {
          ops.put(op("Remove permission", n, "permission", n));
        } else if (e.tag.equals("activity") || e.tag.equals("service")
            || e.tag.equals("receiver") || e.tag.equals("provider")) {
          ops.put(op("Disable " + e.tag, n, "component", e.tag + " " + n));
        }
      }
      int layouts = 0, dex = 0, libs = 0, assets = 0;
      try (ZipFile z = new ZipFile(currentApk())) {
        Enumeration<? extends ZipEntry> en = z.entries();
        while (en.hasMoreElements()) {
          String n = en.nextElement().getName();
          if (n.startsWith("res/layout") && n.endsWith(".xml")) layouts++;
          else if (n.endsWith(".dex")) dex++;
          else if (n.endsWith(".so")) libs++;
          else if (n.startsWith("assets/")) assets++;
        }
      }
      JSONObject root = new JSONObject();
      root.put("operations", ops);
      root.put("layouts", layouts); root.put("dexFiles", dex);
      root.put("nativeLibs", libs); root.put("assets", assets);
      send("showScan", root.toString());
      } catch (Exception e) { fail(e); }
    }).start();
  }

  private JSONObject op(String title, String detail, String kind, String value) throws Exception {
    JSONObject o = new JSONObject();
    o.put("title", title); o.put("detail", detail);
    o.put("kind", kind); o.put("value", value);
    return o;
  }

  @JavascriptInterface public void inspect() {
    new Thread(() -> {
      try {
        if (!currentApk().exists()) throw new IOException("Import an APK first");
        send("showInspect", JSONObject.quote(ApkEngine.inspect(this, currentApk())));
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void dexMethods(String query) {
    new Thread(() -> {
      try {
        if (!currentApk().exists()) throw new IOException("Import an APK first");
        send("showDex", DexTools.listMethods(currentApk(), query, 80));
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void dexDump(String cls, String method) {
    new Thread(() -> {
      try { send("showInspect", JSONObject.quote(DexTools.dumpMethod(currentApk(), cls, method))); }
      catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void dexPatch(String json) {
    try {
      JSONObject d = new JSONObject(json);
      JSONObject cfg = new JSONObject();
      cfg.put("authorized", d.optBoolean("authorized"));
      cfg.put("dexPatches", new JSONArray().put(d));
      applyEdit(cfg.toString());
    } catch (Exception e) { fail(e); }
  }

  private File projectsDir() {
    File d = new File(getFilesDir(), "projects");
    if (!d.exists()) d.mkdirs();
    return d;
  }
  private JSONArray listProjects() throws Exception {
    JSONArray out = new JSONArray();
    File[] dirs = projectsDir().listFiles(File::isDirectory);
    if (dirs != null) {
      Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
      for (File d : dirs) {
        File meta = new File(d, "meta.json");
        if (!meta.exists()) continue;
        JSONObject o = new JSONObject(readText(meta));
        o.put("id", d.getName());
        out.put(o);
      }
    }
    return out;
  }

  @JavascriptInterface public void saveProject(String name) {
    new Thread(() -> {
      try {
        if (!currentApk().exists()) throw new IOException("Import an APK first");
        File d = new File(projectsDir(), "p" + System.currentTimeMillis());
        d.mkdirs();
        copyFile(currentApk(), new File(d, "current.apk"));
        if (originalApk().exists()) copyFile(originalApk(), new File(d, "original.apk"));
        if (signedApk().exists()) copyFile(signedApk(), new File(d, "signed.apk"));
        JSONObject meta = new JSONObject();
        meta.put("name", name == null || name.trim().isEmpty()
            ? ApkEngine.info(this, currentApk()).name : name.trim());
        meta.put("updated", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()));
        writeText(new File(d, "meta.json"), meta.toString());
        history("Saved project " + meta.getString("name"));
        result("Project saved.");
        send("refreshState", "");
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void openProject(String id) {
    new Thread(() -> {
      try {
        File d = projectDir(id);
        copyFile(new File(d, "current.apk"), currentApk());
        File orig = new File(d, "original.apk");
        if (orig.exists()) copyFile(orig, originalApk());
        File signed = new File(d, "signed.apk");
        if (signed.exists()) copyFile(signed, signedApk()); else signedApk().delete();
        send("showApk", ApkEngine.info(this, currentApk()).toJson());
        send("refreshState", "");
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void duplicateProject(String id) {
    new Thread(() -> {
      try {
        File src = projectDir(id);
        File dst = new File(projectsDir(), "p" + System.currentTimeMillis());
        dst.mkdirs();
        for (File f : src.listFiles()) copyFile(f, new File(dst, f.getName()));
        JSONObject meta = new JSONObject(readText(new File(dst, "meta.json")));
        meta.put("name", meta.optString("name") + " copy");
        writeText(new File(dst, "meta.json"), meta.toString());
        send("refreshState", "");
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void deleteProject(String id) {
    new Thread(() -> {
      try { deleteTree(projectDir(id)); send("refreshState", ""); }
      catch (Exception e) { fail(e); }
    }).start();
  }

  private File projectDir(String id) throws IOException {
    if (id == null || !id.matches("[A-Za-z0-9_-]+")) throw new IOException("Bad project id");
    File d = new File(projectsDir(), id);
    if (!d.isDirectory()) throw new IOException("Project not found");
    return d;
  }

  private File backupDir() {
    File d = new File(getFilesDir(), "backups");
    if (!d.exists()) d.mkdirs();
    return d;
  }
  private File latestBackup() {
    File[] f = backupDir().listFiles();
    if (f == null || f.length == 0) return null;
    Arrays.sort(f, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
    return f[0];
  }

  @JavascriptInterface public void backupCreate(String password) {
    new Thread(() -> {
      try {
        File zip = new File(getCacheDir(), "backup.zip");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip))) {
          addTree(z, projectsDir(), "projects");
          addTree(z, IconPacks.dir(this), "packs");
          if (currentApk().exists()) addFile(z, currentApk(), "current.apk");
          if (signedApk().exists()) addFile(z, signedApk(), "signed.apk");
        }
        byte[] plain = readAll(zip);
        zip.delete();
        String pw = cleanPassword(password);
        File out = new File(backupDir(), "backup-" + System.currentTimeMillis() + ".ambak");
        try (OutputStream o = new FileOutputStream(out)) { o.write(encrypt(plain, pw)); }
        File[] all = backupDir().listFiles();
        if (all != null && all.length > 5) {
          Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
          for (int i = 0; i < all.length - 5; i++) all[i].delete();
        }
        history("Created encrypted backup");
        result("Encrypted backup created (" + (out.length() / 1024) + " KB, "
            + (pw.isEmpty() ? "device-key" : "password") + " encrypted). Export it from Settings to keep a copy off-device.");
        send("refreshState", "");
      } catch (Exception e) { fail(e); }
    }).start();
  }

  @JavascriptInterface public void backupExport() {
    if (latestBackup() == null) { fail(new IOException("Create a backup first")); return; }
    runOnUiThread(() -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
        .putExtra(Intent.EXTRA_TITLE, "appmechanic-backup.ambak"), EXPORT_BACKUP));
  }

  @JavascriptInterface public void backupRestore(String password) {
    pendingBackupPassword = cleanPassword(password);
    pick(PICK_BACKUP, "*/*");
  }

  private String cleanPassword(String p) {
    return p == null || p.equals("undefined") || p.equals("null") ? "" : p;
  }

  private void restoreBackup(File encryptedFile, String password) throws Exception {
    byte[] plain = decrypt(readAll(encryptedFile), password);
    File zip = new File(getCacheDir(), "restore.zip");
    try (OutputStream o = new FileOutputStream(zip)) { o.write(plain); }
    try (ZipFile z = new ZipFile(zip)) {
      for (ZipEntry e : Collections.list(z.entries())) {
        String name = e.getName();
        if (name.contains("..")) throw new IOException("Unsafe backup entry: " + name);
        File dest;
        if (name.startsWith("projects/")) dest = new File(projectsDir(), name.substring(9));
        else if (name.startsWith("packs/")) dest = new File(IconPacks.dir(this), name.substring(6));
        else if (name.equals("current.apk")) dest = currentApk();
        else if (name.equals("signed.apk")) dest = signedApk();
        else continue;
        dest.getParentFile().mkdirs();
        try (InputStream in = z.getInputStream(e); OutputStream out = new FileOutputStream(dest)) {
          copy(in, out, 1L << 30);
        }
      }
    } finally { zip.delete(); }
  }

  // AES-256-GCM. Format: "AMB1" + mode(1) + salt(16) + iv(12) + ciphertext
  private byte[] encrypt(byte[] plain, String password) throws Exception {
    byte[] salt = new byte[16], iv = new byte[12];
    SecureRandom rnd = new SecureRandom();
    rnd.nextBytes(salt); rnd.nextBytes(iv);
    SecretKey key = password.isEmpty() ? deviceKey() : passwordKey(password, salt);
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write("AMB1".getBytes(StandardCharsets.UTF_8));
    out.write(password.isEmpty() ? 0 : 1);
    out.write(salt); out.write(iv); out.write(c.doFinal(plain));
    return out.toByteArray();
  }

  private byte[] decrypt(byte[] data, String password) throws Exception {
    if (data.length < 33 || !"AMB1".equals(new String(data, 0, 4, StandardCharsets.UTF_8)))
      throw new IOException("Not an AppMechanic backup file");
    int mode = data[4];
    byte[] salt = Arrays.copyOfRange(data, 5, 21), iv = Arrays.copyOfRange(data, 21, 33);
    SecretKey key;
    if (mode == 0) key = deviceKey();
    else {
      if (password.isEmpty()) throw new IOException("This backup needs its password");
      key = passwordKey(password, salt);
    }
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
    try {
      return c.doFinal(data, 33, data.length - 33);
    } catch (AEADBadTagException e) {
      throw new IOException("Backup decryption failed - wrong password or corrupted file");
    }
  }

  private SecretKey deviceKey() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (!ks.containsAlias("am-backup")) {
      KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
      g.init(new KeyGenParameterSpec.Builder("am-backup",
          KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256).build());
      g.generateKey();
    }
    return (SecretKey) ks.getKey("am-backup", null);
  }

  private SecretKey passwordKey(String password, byte[] salt) throws Exception {
    KeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210000, 256);
    return new SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
  }

  static void copy(InputStream in, OutputStream out, long limit) throws IOException {
    byte[] b = new byte[65536];
    int n;
    while ((n = in.read(b)) > 0) {
      if ((limit -= n) < 0) throw new IOException("File too large");
      out.write(b, 0, n);
    }
  }
  private static void copyFile(File a, File b) throws IOException {
    try (InputStream in = new FileInputStream(a); OutputStream out = new FileOutputStream(b)) {
      copy(in, out, 1L << 30);
    }
  }
  private static byte[] readAll(File f) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (InputStream in = new FileInputStream(f)) { copy(in, out, 1L << 30); }
    return out.toByteArray();
  }
  private static String readText(File f) throws IOException {
    return new String(readAll(f), StandardCharsets.UTF_8);
  }
  private static void writeText(File f, String s) throws IOException {
    try (OutputStream o = new FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
  }
  private static void deleteTree(File f) {
    if (f.isDirectory()) { File[] c = f.listFiles(); if (c != null) for (File x : c) deleteTree(x); }
    f.delete();
  }
  private void addTree(ZipOutputStream z, File dir, String prefix) throws IOException {
    File[] files = dir.listFiles();
    if (files == null) return;
    for (File f : files) {
      if (f.isDirectory()) addTree(z, f, prefix + "/" + f.getName());
      else addFile(z, f, prefix + "/" + f.getName());
    }
  }
  private void addFile(ZipOutputStream z, File f, String name) throws IOException {
    z.putNextEntry(new ZipEntry(name));
    try (InputStream in = new FileInputStream(f)) { copy(in, z, 1L << 30); }
    z.closeEntry();
  }


  // ---------- auth ----------
  private AuthHelper.Callback authCallback() {
    return new AuthHelper.Callback() {
      @Override public void onAuth(String name, String email) {
        history("Signed in as " + email);
        send("onAuth", JSONObject.quote(name) + "," + JSONObject.quote(email));
      }
      @Override public void onError(String message) { fail(new IOException(message)); }
    };
  }
  @JavascriptInterface public void signInGoogle() {
    runOnUiThread(() -> AuthHelper.signInGoogle(this, authCallback()));
  }
  @JavascriptInterface public void signInEmail(String email, String password) {
    AuthHelper.signInEmail(this, email, password, authCallback());
  }
  @JavascriptInterface public void createAccount(String email, String password) {
    AuthHelper.createAccount(this, email, password, authCallback());
  }
  @JavascriptInterface public void resetPassword(String email) {
    AuthHelper.resetPassword(this, email, authCallback());
  }
  @JavascriptInterface public void signOut() { AuthHelper.signOut(this); }

  @JavascriptInterface public void toast(String msg) {
    runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
  }
}

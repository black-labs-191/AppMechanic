package com.blacklabs.appmechanic;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.*;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

public class MainActivity extends Activity {
  private WebView web;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.setWebChromeClient(new WebChromeClient());
    web.setWebViewClient(new WebViewClient() {
      @Override public void onPageFinished(WebView v, String url) {
        v.evaluateJavascript("document.querySelectorAll('#login [disabled]').forEach(e=>{e.disabled=false;if(e.tagName==='BUTTON')e.onclick=()=>alert('Online sign-in needs your Firebase config. Use guest mode.')});document.querySelector('#login small').textContent='Sign in to backup projects, sync patches, and access your studio.'", null);
      }
    });
    web.addJavascriptInterface(this, "Native");
    web.loadUrl("file:///android_asset/index.html");
    setContentView(web);
  }

  private void send(String fn, Object data) {
    runOnUiThread(() -> web.evaluateJavascript(fn + "(" + data + ")", null));
  }
  private void fail(Exception e) { send("fail", JSONObject.quote(String.valueOf(e.getMessage()))); }

  @JavascriptInterface public void apps() {
    new Thread(() -> {
      try {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        JSONArray out = new JSONArray();
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
          PackageInfo p = pm.getPackageInfo(r.activityInfo.packageName, 0);
          out.put(new JSONObject().put("name", r.loadLabel(pm).toString())
              .put("sub", p.packageName + " · " + p.versionName));
        }
        send("showApps", out);
      } catch (Exception e) { fail(e); }
    }).start();
  }

  private void pick(int code) {
    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), code);
  }
  @JavascriptInterface public void pickPack() { runOnUiThread(() -> pick(1)); }
  @JavascriptInterface public void pickApk() { runOnUiThread(() -> pick(2)); }

  @Override protected void onActivityResult(int code, int result, Intent data) {
    if (result != RESULT_OK || data == null) return;
    new Thread(() -> {
      File tmp = new File(getCacheDir(), "import" + code + ".tmp");
      try {
        if (code == 3) {
          try (InputStream in = new FileInputStream(new File(getCacheDir(), "signed.apk"));
               OutputStream out = getContentResolver().openOutputStream(data.getData())) { copy(in, out, 1L << 30); }
          runOnUiThread(() -> Toast.makeText(this, "Signed APK saved", Toast.LENGTH_LONG).show());
          return;
        }
        try (InputStream in = getContentResolver().openInputStream(data.getData());
             OutputStream out = new FileOutputStream(tmp)) { copy(in, out, 512L << 20); }
        if (code == 1) {
          try (ZipFile z = new ZipFile(tmp)) { }
          if (!tmp.renameTo(new File(getFilesDir(), "pack.zip"))) throw new IOException("Could not save pack");
          icons();
        } else {
          PackageInfo p = getPackageManager().getPackageArchiveInfo(tmp.getPath(), PackageManager.GET_PERMISSIONS);
          if (p == null) throw new IOException("Not a readable APK");
          p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = tmp.getPath();
          String label = p.applicationInfo.loadLabel(getPackageManager()).toString();
          StringBuilder s = new StringBuilder("Name: " + label + "\nPackage: " + p.packageName + "\nVersion: " + p.versionName
              + "\nTarget SDK: " + p.applicationInfo.targetSdkVersion + "\n\nPermissions:\n");
          if (p.requestedPermissions != null) for (String x : p.requestedPermissions) s.append(x).append('\n');
          send("showApk", JSONObject.quote(s.toString()));
          File edit = new File(getCacheDir(), "edit.apk");
          if (!tmp.renameTo(edit)) throw new IOException("Could not prepare APK");
          runOnUiThread(() -> QuickEdit.offer(this, edit, label, p.versionName, p.versionCode));
        }
      } catch (Exception e) { fail(e); }
      finally { tmp.delete(); }
    }).start();
  }

  static void copy(InputStream in, OutputStream out, long limit) throws IOException {
    byte[] b = new byte[65536];
    int n;
    while ((n = in.read(b)) > 0) {
      if ((limit -= n) < 0) throw new IOException("File too large");
      out.write(b, 0, n);
    }
  }

  @JavascriptInterface public void icons() {
    File f = new File(getFilesDir(), "pack.zip");
    if (!f.exists()) return;
    try (ZipFile z = new ZipFile(f)) {
      JSONArray out = new JSONArray();
      for (ZipEntry e : Collections.list(z.entries()))
        if (e.getName().toLowerCase(Locale.ROOT).endsWith(".png")) out.put(e.getName());
      send("showIcons", out);
    } catch (Exception e) { fail(e); }
  }

  @JavascriptInterface public String icon(String name) {
    try (ZipFile z = new ZipFile(new File(getFilesDir(), "pack.zip"))) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = z.getInputStream(z.getEntry(name))) { copy(in, out, 2L << 20); }
      return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    } catch (Exception e) { return ""; }
  }
}

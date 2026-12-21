package com.blacklabs.appmechanic;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import java.io.*;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import org.json.*;

/** PackageManager boundary. Inventory is activity-local. No IDs or paths supplied by a web page
 * are used as file paths. Check the installed version again after every picker round trip. */
@SuppressWarnings("deprecation")
final class InstalledApps {
    private final PackageManager pm;
    private final Map<String,ApplicationInfo> visible = new HashMap<>();
    private final String self;

    InstalledApps(Context context) {
        pm = context.getPackageManager();
        self = context.getPackageName();
    }

    static String code(PackageInfo p) {
        return Long.toString(Build.VERSION.SDK_INT>=28 ? p.getLongVersionCode() : p.versionCode);
    }

    private String label(ApplicationInfo a) {
        try {
            String value = a.loadLabel(pm).toString().replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
            if (!value.isEmpty()) return value.substring(0,Math.min(value.length(),120));
        } catch (RuntimeException ignored) {}
        return a.packageName;
    }

    private JSONObject summary(ApplicationInfo a) throws JSONException {
        return new JSONObject().put("name",a.packageName).put("label",label(a))
            .put("system",(a.flags & ApplicationInfo.FLAG_SYSTEM)!=0).put("enabled",a.enabled)
            .put("splitCount",a.splitPublicSourceDirs==null?0:a.splitPublicSourceDirs.length);
    }

    JSONArray list() throws Exception {
        List<PackageInfo> apps = pm.getInstalledPackages(0);
        JSONArray result = new JSONArray();
        visible.clear();
        for (PackageInfo info : apps) {
            ApplicationInfo a=info.applicationInfo;
            if (a==null || a.publicSourceDir==null || (a.flags & ApplicationInfo.FLAG_INSTALLED)==0) continue;
            visible.put(a.packageName,a);
            result.put(summary(a).put("version",info.versionName).put("updated",info.lastUpdateTime)
                    .put("installed",info.firstInstallTime));
        }
        return result;
    }

    private String icon(ApplicationInfo a) {
        try {
            Drawable d = a.loadIcon(pm);
            Bitmap bmp = Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888);
            Rect previous = d.copyBounds();
            d.setBounds(0,0,80,80);
            d.draw(new Canvas(bmp));
            d.setBounds(previous);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG,100,out);
            bmp.recycle();
            return "data:image/png;base64,"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
        } catch (RuntimeException unavailable) { return ""; }
    }

    JSONObject icons(JSONArray ids) throws Exception {
        if (ids.length()>20) throw new IOException("Request fewer icons.");
        JSONObject result = new JSONObject();
        for (int i=0;i<ids.length();i++) {
            ApplicationInfo a=visible.get(ids.getString(i));
            if (a!=null) result.put(a.packageName,icon(a));
        }
        return result;
    }

    PackageInfo resolve(JSONObject request, boolean rich) throws Exception {
        String name=request.getString("name");
        if (!visible.containsKey(name)) throw new IOException("Refresh the visible app list first.");
        int flags = rich ? PackageManager.GET_PERMISSIONS | PackageManager.GET_ACTIVITIES |
                PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.GET_SERVICES |
                PackageManager.MATCH_DISABLED_COMPONENTS | (Build.VERSION.SDK_INT>=28 ?
                PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES) : 0;
        PackageInfo p;
        try { p=pm.getPackageInfo(name,flags); }
        catch (PackageManager.NameNotFoundException missing) {
            throw new IOException("App is no longer visible. Refresh the list.");
        }
        if (p.applicationInfo==null || p.applicationInfo.publicSourceDir==null ||
                (!"appInfo".equals(request.optString("op")) &&
                (!code(p).equals(request.optString("versionCode")) ||
                 p.lastUpdateTime!=request.optLong("updated",-1)))) {
            throw new IOException("This installation changed. Reopen its details first.");
        }
        return p;
    }

    static PackageFiles files(PackageInfo p) {
        ApplicationInfo a=p.applicationInfo;
        List<File> splits=new ArrayList<>();
        if (a.splitPublicSourceDirs!=null) for(String path:a.splitPublicSourceDirs) splits.add(new File(path));
        return new PackageFiles(new File(a.publicSourceDir),splits,p.splitNames);
    }

    private static void components(JSONArray rows, ComponentInfo[] items, String type) throws JSONException {
        if (items==null) return;
        for (ComponentInfo c:items) rows.put(new JSONObject().put("type",type).put("name",c.name)
                .put("exported",c.exported).put("enabled",c.enabled));
    }

    private static JSONArray certificates(PackageInfo p) throws Exception {
        JSONArray rows = new JSONArray();
        Signature[] signatures = Build.VERSION.SDK_INT>=28 ?
                (p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()) : p.signatures;
        if (signatures!=null) for (Signature sig : signatures) {
            byte[] der=sig.toByteArray();
            JSONObject row = new JSONObject().put("sha256",PackageFiles.hex(
                    MessageDigest.getInstance("SHA-256").digest(der)));
            try {
                X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(der));
                row.put("subject",cert.getSubjectX500Principal().getName()).put("expires",cert.getNotAfter().getTime());
            } catch (java.security.cert.CertificateException unavailable) { /* fingerprint remains usable */ }
            rows.put(row);
        }
        return rows;
    }

    JSONObject details(PackageInfo p) throws Exception {
        ApplicationInfo a=p.applicationInfo;
        JSONArray components=new JSONArray(), permissions=new JSONArray();
        components(components,p.activities,"Activity");
        components(components,p.services,"Service");
        components(components,p.receivers,"Receiver");
        components(components,p.providers,"Provider");
        if (p.requestedPermissions!=null) for (int i=0;i<p.requestedPermissions.length;i++) {
            JSONObject row=new JSONObject().put("name",p.requestedPermissions[i]);
            if (p.requestedPermissionsFlags!=null && i<p.requestedPermissionsFlags.length)
                row.put("granted",(p.requestedPermissionsFlags[i]&PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0);
            permissions.put(row);
        }
        PackageFiles files=files(p);
        JSONObject info=summary(a).put("version",p.versionName).put("versionCode",code(p))
            .put("min",a.minSdkVersion).put("target",a.targetSdkVersion)
            .put("installed",p.firstInstallTime).put("updated",p.lastUpdateTime)
            .put("debuggable",(a.flags & ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            .put("launchable",!self.equals(p.packageName) && pm.getLaunchIntentForPackage(p.packageName)!=null)
            .put("permissions",permissions).put("components",components)
            .put("certificates",certificates(p)).put("parts",files.parts()).put("inventory",files.inventory());
        try {
            info.put("installer",Build.VERSION.SDK_INT>=30 ?
                    pm.getInstallSourceInfo(p.packageName).getInstallingPackageName() :
                    pm.getInstallerPackageName(p.packageName));
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {}
        try (Archive archive=new Archive(new File(a.publicSourceDir))) {
            JSONObject manifest=new VisualIndex(archive).manifest(archive);
            info.put("networkConfig",manifest.optString("networkConfig","No explicit base resource"));
        } catch (IOException | JSONException | SecurityException unsupported) {}
        return info;
    }

    Intent intent(PackageInfo p, boolean settings) throws IOException {
        if (settings) return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package",p.packageName,null));
        Intent launch=pm.getLaunchIntentForPackage(p.packageName);
        if (launch==null || self.equals(p.packageName)) throw new IOException("No available launcher activity.");
        return launch;
    }
}

package com.blacklabs.appmechanic;

import android.content.pm.*;
import android.os.Build;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.util.*;
import org.json.*;

/** Read-only diagnostics. No APK classes or native libraries are loaded. */
final class PackageAudit {
    final JSONObject report;
    private final Inventory files;

    @SuppressWarnings("deprecation")
    PackageAudit(PackageManager manager,File apk) throws Exception {
        try(Archive source=new Archive(apk)){
            if(source.wrapped)throw new IOException("Select a standalone APK for verification.");
            files=new Inventory(source);
        }
        int flags=PackageManager.GET_PERMISSIONS|PackageManager.GET_ACTIVITIES|PackageManager.GET_SERVICES|
            PackageManager.GET_PROVIDERS|PackageManager.GET_RECEIVERS|PackageManager.MATCH_DISABLED_COMPONENTS|
            (Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES);
        PackageInfo p=manager.getPackageArchiveInfo(apk.getPath(),flags);
        if(p==null||p.applicationInfo==null)throw new IOException("Android cannot parse the selected standalone APK.");
        ApplicationInfo a=p.applicationInfo;
        JSONArray components=new JSONArray(), permissions=new JSONArray();
        InstalledApps.components(components,p.activities,"Activity");
        InstalledApps.components(components,p.services,"Service");
        InstalledApps.components(components,p.receivers,"Receiver");
        InstalledApps.components(components,p.providers,"Provider");
        if(p.requestedPermissions!=null)for(String value:p.requestedPermissions)permissions.put(value);
        report=files.summary().put("name",p.packageName).put("version",p.versionName).put("versionCode",InstalledApps.code(p))
            .put("sha256",FlowPackage.hash(apk)).put("bytes",apk.length()).put("minimum",a.minSdkVersion).put("target",a.targetSdkVersion)
            .put("debuggable",(a.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            .put("backup",(a.flags&ApplicationInfo.FLAG_ALLOW_BACKUP)!=0)
            .put("certificates",InstalledApps.certificates(p)).put("permissions",permissions).put("components",components);
        try{
            ApkVerifier.Result check=new ApkVerifier.Builder(apk).build().verify();
            report.put("signature",check.isVerified()?"Verified":"Failed").put("v1",check.isVerifiedUsingV1Scheme())
                .put("v2",check.isVerifiedUsingV2Scheme()).put("v3",check.isVerifiedUsingV3Scheme());
        }catch(Exception|LinkageError unavailable){
            report.put("signature","Unavailable · "+unavailable.getClass().getSimpleName());
        }
    }
    JSONObject compare(PackageAudit next) throws Exception {
        JSONObject changes=files.compare(next.files);
        for(String key:new String[]{"permissions","components","certificates"}){
            Set<String> a=names(report.getJSONArray(key)),b=names(next.report.getJSONArray(key));
            Set<String> added=new TreeSet<>(b);added.removeAll(a);
            a.removeAll(b);
            changes.put(key,new JSONObject().put("added",new JSONArray(added)).put("removed",new JSONArray(a)));
        }
        return new JSONObject().put("original",report).put("candidate",next.report).put("changes",changes);
    }
    private static Set<String> names(JSONArray values) throws Exception {
        Set<String> names=new TreeSet<>();
        for(int i=0;i<values.length();i++){
            JSONObject row=values.optJSONObject(i);
            if(row==null)names.add(values.getString(i));
            else if(row.has("sha256"))names.add(row.getString("sha256"));
            else names.add(row.getString("type")+" "+row.getString("name")+
                (row.getBoolean("exported")?" · exported":"")+(row.getBoolean("enabled")?"":" · disabled"));
        }
        return names;
    }
}

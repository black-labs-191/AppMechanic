package com.blacklabs.appmechanic;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.security.keystore.*;
import java.io.*;
import java.nio.file.Files;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import org.json.*;

/** Immutable revisions. A failed build leaves its pre-build checkpoint available. */
final class FlowStore {
    interface Progress { void stage(String message); }
    private final Context context;
    private final File root;
    private static final String ALIAS="studio-development-v1";

    FlowStore(Context context) throws IOException {
        this.context=context;
        root=new File(context.getNoBackupFilesDir(),"flows");
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Private workspace unavailable");
    }
    private static String text(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()),"UTF-8");
    }
    private static void write(File file,String text) throws Exception {
        try(FileOutputStream out=new FileOutputStream(file)){
            out.write(text.getBytes("UTF-8"));out.getFD().sync();
        }
    }
    private byte[] asset(String name) throws Exception {
        try(InputStream in=context.getAssets().open("runtime/"+name)){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            Archive.copy(in,bytes,Archive.MB);
            return bytes.toByteArray();
        }
    }
    private File revision(String key) throws IOException {
        Blueprint.require(key.matches("[0-9a-f-]{36}"),"Invalid revision ID");
        File dir=new File(root,key);
        Blueprint.require(dir.isDirectory(),"Revision unavailable");
        return dir;
    }
    File checked(String key,boolean apk) throws Exception {
        File dir=revision(key);
        JSONObject meta=new JSONObject(text(new File(dir,apk?"build.json":"meta.json")));
        File data=new File(dir,apk?"app.apk":"project.json");
        Blueprint.require(data.isFile() && FlowPackage.hash(data).equals(meta.getString("sha256")),
            "Integrity check failed. Select another revision.");
        return data;
    }
    String open(String key) throws Exception {return text(checked(key,false));}

    JSONArray list() throws Exception {
        File[] items=root.listFiles(f->f.isDirectory() && !f.getName().startsWith("."));
        if(items==null)throw new IOException("Cannot read revisions");
        Arrays.sort(items,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        JSONArray rows=new JSONArray();
        for(File dir:items){
            JSONObject row=new JSONObject(text(new File(dir,"meta.json")));
            File build=new File(dir,"build.json");
            if(build.isFile())row.put("artifact",new JSONObject(text(build)));
            rows.put(row);
        }
        return rows;
    }
    private static synchronized KeyStore.PrivateKeyEntry signer() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(!store.containsAlias(ALIAS)){
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .build());
            generator.generateKeyPair();
        }
        return (KeyStore.PrivateKeyEntry)store.getEntry(ALIAS,null);
    }
    JSONObject save(String raw,boolean build,Progress progress) throws Exception {
        JSONObject data=Blueprint.read(raw);
        Blueprint.require(root.getUsableSpace()>4L*Archive.MB,"Free at least 4 MiB for a checkpoint");
        progress.stage("Saving recovery snapshot…");
        String key=UUID.randomUUID().toString();
        File temp=new File(root,"."+key),dir=new File(root,key);
        Blueprint.require(temp.mkdir(),"Cannot open staging directory");
        File src=new File(temp,"project.json");
        write(src,raw);
        JSONObject row=new JSONObject().put("key",key).put("id",data.getString("id"))
            .put("name",data.getString("name")).put("time",System.currentTimeMillis())
            .put("sha256",FlowPackage.hash(src));
        write(new File(temp,"meta.json"),row.toString());
        Blueprint.require(temp.renameTo(dir),"Cannot commit revision");
        if(!build)return row;
        long start=System.currentTimeMillis();
        File stage=new File(dir,"stage");
        Blueprint.require(stage.mkdir(),"Cannot stage build");
        try{
            progress.stage("Loading local development key…");
            KeyStore.PrivateKeyEntry entry=signer();
            progress.stage("Packaging and signing APK…");
            FlowPackage.build(stage,asset("template.axml"),asset("classes.dex"),open(key),
                    entry.getPrivateKey(),(X509Certificate)entry.getCertificate());
            progress.stage("Checking package identity and permissions…");
            File app=new File(stage,"app.apk");
            PackageInfo parsed=context.getPackageManager().getPackageArchiveInfo(app.getAbsolutePath(),
                PackageManager.GET_ACTIVITIES|PackageManager.GET_PERMISSIONS);
            Blueprint.require(parsed!=null && ("studio.local."+data.getString("id")).equals(parsed.packageName)
                && parsed.activities!=null && parsed.activities.length==1 && parsed.requestedPermissions==null,
                "Android package verification failed");
            JSONObject artifact=new JSONObject().put("package",parsed.packageName).put("bytes",app.length())
                .put("sha256",FlowPackage.hash(app)).put("ms",System.currentTimeMillis()-start);
            write(new File(stage,"build.json"),artifact.toString());
            Blueprint.require(app.renameTo(new File(dir,"app.apk")) &&
                new File(stage,"build.json").renameTo(new File(dir,"build.json")),"Cannot publish build");
            return row.put("artifact",artifact);
        }catch(Exception e){
            throw new IOException("Build failed at "+e.getClass().getSimpleName()+". "+String.valueOf(e.getMessage())+". Snapshot saved.");
        }finally{
            File[] leftovers=stage.listFiles();
            if(leftovers!=null)for(File item:leftovers)item.delete();
            stage.delete();
        }
    }
}

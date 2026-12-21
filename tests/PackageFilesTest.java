package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.*;

public class PackageFilesTest {
    static void check(boolean value) { if(!value) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        File a=File.createTempFile("left",".apk"),b=File.createTempFile("right",".apk");
        a.deleteOnExit();b.deleteOnExit();
        for(File f:new File[]{a,b})try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){
            for(String path:new String[]{"AndroidManifest.xml","assets/data",f==a?"added":"gone"}){
                z.putNextEntry(new ZipEntry(path));
                z.write((path.equals("assets/data")&&f==a?"first":"second").getBytes("UTF-8"));
            }
        }
        try(Archive left=new Archive(a);Archive right=new Archive(b)){
            Inventory original=new Inventory(left),candidate=new Inventory(right);
            check(candidate.waste==12 && candidate.duplicates.length()==2);
            JSONObject changes=original.compare(candidate);
            check(changes.getJSONArray("modified").getString(0).equals("assets/data"));
            check(changes.getJSONArray("added").getString(0).equals("gone"));
            check(changes.getJSONArray("removed").getString(0).equals("added"));
            check(candidate.compare(candidate).getJSONArray("modified").length()==0);
            Thread.currentThread().interrupt();
            try{new Inventory(left);throw new AssertionError("Ignored interrupt");}
            catch(InterruptedIOException stopped){Thread.interrupted();}
        }
        File apk=new File("out/AppMechanic.apk");
        File split=File.createTempFile("fixture",".apk");
        split.deleteOnExit();
        try (ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(split))) {
            zip.putNextEntry(new ZipEntry("lib/arm64-v8a/libfixture.so"));
            zip.write(new byte[]{1,2,3,4});
            zip.putNextEntry(new ZipEntry("res/raw/sample.bin"));
        }
        PackageFiles files=new PackageFiles(apk,Collections.singletonList(split),new String[]{"../odd"});
        JSONObject inv=files.inventory();
        check(!inv.getBoolean("partial") && inv.getInt("dex")==1 && inv.getInt("nativeCount")==1);
        check(inv.getJSONArray("abis").getString(0).equals("arm64-v8a"));
        check(inv.getInt("resources")>1 && inv.getInt("assets")>0);
        ByteArrayOutputStream copy=new ByteArrayOutputStream();
        files.copyBase(copy,null);
        check(Arrays.equals(copy.toByteArray(),Files.readAllBytes(apk.toPath())));
        ByteArrayOutputStream bundle=new ByteArrayOutputStream();
        List<Integer> progress=new ArrayList<>();
        files.exportSet(bundle,"com.blacklabs.appmechanic","5",progress::add);
        check(progress.size()==2 && progress.get(1)==apk.length()+split.length());
        File set=File.createTempFile("set",".apks");
        set.deleteOnExit();
        Files.write(set.toPath(),bundle.toByteArray());
        try(Archive archive=new Archive(set,true)){
            check(archive.entries.size()==2);
            check(Arrays.equals(archive.read("base.apk",Archive.MAX,true),copy.toByteArray()));
            try{archive.read("../bad.apk",100,true);throw new AssertionError();}catch(IOException expected){}
        }
        try(Archive ignored=new Archive(a,true)){throw new AssertionError("Accepted empty APK set");}
        catch(IOException expected){}
        Map<String,byte[]> entries=new LinkedHashMap<>();
        try (ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(bundle.toByteArray()))) {
            ZipEntry e;
            while ((e=in.getNextEntry())!=null) {
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                Archive.copy(in,out,Archive.MAX);
                entries.put(e.getName(),out.toByteArray());
            }
        }
        check(entries.size()==3 && Arrays.equals(entries.get("base.apk"),copy.toByteArray()));
        check(Arrays.equals(entries.get("split-1.apk"),Files.readAllBytes(split.toPath())));
        JSONArray parts=new JSONObject(new String(entries.get("package.json"),"UTF-8")).getJSONArray("parts");
        for(int i=0;i<parts.length();i++){
            JSONObject part=parts.getJSONObject(i);
            byte[] bytes=entries.get(part.getString("file"));
            check(bytes.length==part.getLong("size"));
            check(PackageFiles.hex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(part.getString("sha256")));
        }
        PackageFiles missing=new PackageFiles(new File("out/absent.apk"),Collections.emptyList(),null);
        check(missing.inventory().getBoolean("partial"));
        try { missing.copyBase(copy,null); throw new AssertionError(); }
        catch(IOException expected) {}
        System.out.println("APK copy, split backup, digest, inventory and missing-file tests passed");
    }
}

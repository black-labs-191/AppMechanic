package com.blacklabs.appmechanic;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipEntry;
import org.json.*;

/** Per-entry content hashes, measured without unpacking arbitrary paths to disk. */
final class Inventory {
    static final int LIMIT=256*Archive.MB;
    final Map<String,String> hashes=new TreeMap<>();
    final Map<String,Long> sizes=new TreeMap<>();
    final JSONArray duplicates=new JSONArray();
    long bytes,waste;

    Inventory(Archive source) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        Map<String,String> first=new HashMap<>();
        OutputStream sink=new OutputStream(){
            @Override public void write(int one){}
            @Override public void write(byte[] b,int start,int count){}
        };
        for(Map.Entry<String,ZipEntry> entry:source.entries.entrySet()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Scan cancelled");
            if(entry.getValue().isDirectory())continue;
            String path=entry.getKey();
            long size=entry.getValue().getSize();
            if(size<0||size>LIMIT-bytes||hashes.size()>=20000||path.length()>512)
                throw new IOException("Scan limit reached (256 MiB, 20,000 files, 512 characters per path).");
            digest.reset();
            source.write(path,new DigestOutputStream(sink,digest),(int)size,true);
            String hash=PackageFiles.hex(digest.digest());
            bytes+=size;
            hashes.put(path,hash);
            sizes.put(path,size);
            String original=first.putIfAbsent(hash,path);
            if(original!=null && size>0){
                waste+=size;
                duplicates.put(new JSONObject().put("first",original).put("copy",path).put("bytes",size));
            }
        }
    }
    JSONObject summary() throws Exception {
        List<String> largest=new ArrayList<>(sizes.keySet());
        largest.sort((a,b)->Long.compare(sizes.get(b),sizes.get(a)));
        JSONArray files=new JSONArray();
        for(String name:largest.subList(0,Math.min(20,largest.size())))
            files.put(new JSONObject().put("path",name).put("bytes",sizes.get(name)).put("sha256",hashes.get(name)));
        return new JSONObject().put("files",hashes.size()).put("unpacked",bytes).put("largest",files)
            .put("duplicateCount",duplicates.length()).put("duplicateBytes",waste).put("duplicates",duplicates);
    }
    JSONObject compare(Inventory next) throws Exception {
        JSONArray add=new JSONArray(),remove=new JSONArray(),changed=new JSONArray();
        for(String p:hashes.keySet()){
            if(!next.hashes.containsKey(p))remove.put(p);
            else if(!hashes.get(p).equals(next.hashes.get(p)))changed.put(p);
        }
        for(String p:next.hashes.keySet())if(!hashes.containsKey(p))add.put(p);
        return new JSONObject().put("added",add).put("removed",remove).put("modified",changed);
    }
}

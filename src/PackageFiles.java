package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.zip.*;
import org.json.*;

/** Only the Android adapter chooses input files. Archive entry names are generated here. */
final class PackageFiles {
    private final List<File> files;
    private final String[] names;

    PackageFiles(File base, List<File> splits, String[] names) {
        files = new ArrayList<>();
        files.add(base);
        files.addAll(splits);
        this.names = names;
    }

    private String filename(int i) { return i == 0 ? "base.apk" : "split-"+i+".apk"; }

    JSONArray parts() throws JSONException {
        JSONArray rows = new JSONArray();
        for (int i=0;i<files.size();i++) {
            String name = i==0 ? "Base" : names!=null && names.length>=i ? names[i-1] : "Split "+i;
            rows.put(new JSONObject().put("name",name).put("file",filename(i)).put("size",files.get(i).length()));
        }
        return rows;
    }

    private File readable(int i) throws IOException {
        File f = files.get(i);
        if (!f.isFile() || !f.canRead() || f.length()==0)
            throw new IOException("Package file unavailable. Refresh the app list and check access.");
        return f;
    }

    int copyBase(OutputStream out, IntConsumer progress) throws IOException {
        return copy(readable(0),out,Archive.MAX,progress);
    }

    private static int copy(File f, OutputStream out, int limit, IntConsumer progress) throws IOException {
        long size = f.length();
        if (size>limit) throw new IOException("Package exceeds the 512 MiB limit.");
        try (InputStream in = new FileInputStream(f)) {
            int n = Archive.copy(in,out,limit,progress);
            if (n!=size) throw new IOException("Package changed while copying. Refresh and try again.");
            return n;
        }
    }

    static String hex(byte[] data) {
        StringBuilder text = new StringBuilder();
        for (byte b:data) text.append(String.format(Locale.ROOT,"%02x", b & 255));
        return text.toString();
    }

    void exportSet(OutputStream out, String packageName, String versionCode, IntConsumer progress) throws Exception {
        JSONArray parts = parts();
        long total = 0;
        for (int i=0;i<files.size();i++) total += readable(i).length();
        if (total>Archive.MAX) throw new IOException("Combined package exceeds 512 MiB.");
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            int done = 0;
            for (int i=0;i<files.size();i++) {
                zip.putNextEntry(new ZipEntry(filename(i)));
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                int offset = done;
                done += copy(files.get(i),new DigestOutputStream(zip,sha),Archive.MAX-offset,
                        n -> progress.accept(offset+n));
                zip.closeEntry();
                parts.getJSONObject(i).put("sha256",hex(sha.digest()));
                progress.accept(done);
            }
            JSONObject index = new JSONObject().put("packageName",packageName)
                    .put("versionCode",versionCode).put("parts",parts);
            zip.putNextEntry(new ZipEntry("package.json"));
            zip.write(index.toString(2).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    /** Read directory metadata only. A partial inventory never implies absence. */
    JSONObject inventory() throws JSONException {
        JSONArray libraries = new JSONArray();
        Set<String> abis = new TreeSet<>();
        int resources=0, assets=0, dex=0, nativeCount=0, entries=0;
        boolean partial=false;
        outer: for (int i=0;i<files.size();i++) {
            try (ZipFile zip = new ZipFile(readable(i))) {
                Enumeration<? extends ZipEntry> items = zip.entries();
                while (items.hasMoreElements()) {
                    if (++entries>120000) { partial=true; break outer; }
                    String path=items.nextElement().getName();
                    if (path.startsWith("res/")) resources++;
                    if (path.startsWith("assets/")) assets++;
                    if (path.startsWith("classes") && path.endsWith(".dex") && !path.contains("/")) dex++;
                    if (path.startsWith("lib/") && path.endsWith(".so")) {
                        String[] fields=path.split("/",3);
                        if (fields.length!=3) continue;
                        if (fields[1].length()<=48 && abis.size()<64) abis.add(fields[1]);
                        if (++nativeCount<=200 && path.length()<=512) libraries.put(filename(i)+" · "+path);
                    }
                }
            } catch (IOException | SecurityException e) { partial=true; }
        }
        return new JSONObject().put("abis",new JSONArray(abis)).put("libraries",libraries)
                .put("nativeCount",nativeCount).put("resources",resources).put("assets",assets)
                .put("dex",dex).put("partial",partial);
    }
}

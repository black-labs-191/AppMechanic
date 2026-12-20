package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Single-writer private project store. Only UUIDs, never user labels, resolve to paths. */
final class ProjectVault {
    private final File root;
    ProjectVault(File root) { this.root = root; }

    private File directory(String key) throws IOException {
        if (!key.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw new IOException("Invalid project identifier.");
        return new File(root, key);
    }

    File source(String key) throws IOException {
        File file = new File(directory(key), "base.apk");
        if (!file.isFile()) throw new IOException("Project copy unavailable.");
        return file;
    }

    private String read(File dir, String name, int limit) throws IOException {
        try (InputStream in = new FileInputStream(new File(dir,name))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Archive.copy(in,out,limit);
            return out.toString("UTF-8");
        }
    }

    private JSONObject metadata(File dir) throws Exception {
        return new JSONObject(read(dir,"project.json",4096));
    }

    JSONArray list() throws Exception {
        JSONArray rows = new JSONArray();
        if (!root.exists()) return rows;
        File[] dirs = root.listFiles();
        if (dirs == null) throw new IOException("Cannot read projects.");
        for (File dir : dirs) {
            if (!dir.isDirectory() || dir.getName().startsWith(".")) continue;
            try { rows.put(metadata(directory(dir.getName()))); }
            catch (IOException | JSONException broken) {
                rows.put(new JSONObject().put("unreadable", true));
            }
        }
        return rows;
    }

    private JSONObject label(File dir, JSONObject row, JSONObject req) throws Exception {
        String title = req.optString("title").trim(), tags = req.optString("tags").trim();
        if (title.isEmpty() || title.length()>64 || tags.length()>100)
            throw new IOException("Use a name of 1–64 characters and up to 100 characters of tags.");
        row.put("title",title).put("tags",tags).put("favorite",req.optBoolean("favorite"))
                .put("archived",req.optBoolean("archived"));
        File temp = new File(dir,"label.tmp");
        Files.write(temp.toPath(),row.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(temp.toPath(),new File(dir,"project.json").toPath(),
                StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        return row;
    }

    JSONObject edit(JSONObject req) throws Exception {
        File dir = directory(req.getString("key"));
        return label(dir,metadata(dir),req);
    }

    JSONObject save(File source, Archive archive, JSONObject req) throws Exception {
        if (archive == null || source == null) throw new IOException("Open a project first.");
        String key = UUID.randomUUID().toString();
        File stage = new File(root,"."+key);
        byte[] drafts = req.getJSONArray("drafts").toString().getBytes(StandardCharsets.UTF_8);
        if (drafts.length>2*Archive.MB) throw new IOException("Layout drafts exceed 2 MiB.");
        if (!stage.mkdirs()) throw new IOException("Cannot create a project. Check free storage.");
        try {
            JSONObject row = label(stage,new JSONObject().put("key",key).put("created",System.currentTimeMillis())
                    .put("sample",req.optBoolean("sample")).put("size",source.length()),req);
            try (InputStream in = new FileInputStream(source);
                 OutputStream out = new FileOutputStream(new File(stage,"base.apk"))) {
                if (Archive.copy(in,out,Archive.MAX)!=source.length()) throw new IOException("Incomplete copy.");
            }
            Files.write(new File(stage,"drafts.json").toPath(),drafts);
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                    new FileOutputStream(new File(stage,"assets.bin"))))) {
                out.writeInt(archive.edits.size());
                for (Map.Entry<String,byte[]> e : archive.edits.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeInt(e.getValue().length);
                    out.write(e.getValue());
                }
            }
            Files.move(stage.toPath(),directory(key).toPath(),StandardCopyOption.ATOMIC_MOVE);
            return row;
        } finally {
            File[] unfinished = stage.listFiles();
            if (unfinished != null) for (File file : unfinished) file.delete();
            stage.delete();
        }
    }

    void restore(String key, Archive candidate, JSONObject info) throws Exception {
        File dir = directory(key);
        JSONObject row = metadata(dir), sizes = new JSONObject();
        if (!key.equals(row.getString("key")) || source(key).length()!=row.getLong("size"))
            throw new IOException("Project metadata does not match the stored package.");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new FileInputStream(new File(dir,"assets.bin"))))) {
            int count = in.readInt(), remaining = 16*Archive.MB;
            if (count<0 || count>candidate.entries.size()) throw new IOException("Invalid asset count.");
            while (count-->0) {
                String path = in.readUTF();
                int length = in.readInt();
                if (length<0 || length>Archive.IMAGE || length>remaining || sizes.has(path))
                    throw new IOException("Invalid saved asset.");
                remaining -= length;
                byte[] data = new byte[length];
                in.readFully(data);
                candidate.save(path,data);
                sizes.put(path,length);
            }
        }
        info.put("sample",row.getBoolean("sample")).put("title",row.getString("title"))
            .put("tags",row.getString("tags")).put("sizes",sizes)
            .put("drafts",new JSONArray(read(dir,"drafts.json",2*Archive.MB)));
    }
}

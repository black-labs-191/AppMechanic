package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Offline tests for backup, restore, deletion and integrity checks. */
public final class ProjectArchiveTest {
    private static final String KEY = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER = "22222222-2222-2222-2222-222222222222";
    interface Action { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        File temp = Files.createTempDirectory("appmechanic-backup").toFile();
        try { run(temp); } finally { deleteTree(temp); }
        System.out.println("ProjectArchiveTest passed");
    }
    private static void run(File temp) throws Exception {
        File root = new File(temp, "root");
        File dir = new File(root, KEY);
        if (!dir.mkdirs()) throw new IOException("cannot create test project");
        byte[] base = {1, 2, 3, 4};
        write(new File(dir, "project.json"), projectJson(KEY, "Backup test", "").getBytes(StandardCharsets.UTF_8));
        write(new File(dir, "base.apk"), base);
        write(new File(dir, "drafts.json"), "[]".getBytes(StandardCharsets.UTF_8));
        JSONObject copy = ProjectArchive.duplicate(root, KEY);
        check(!copy.optBoolean("archived") && !copy.optBoolean("favorite"), "copy starts active and unstarred");
        String copyKey = copy.getString("key");
        check(!KEY.equals(copyKey), "duplicate has an independent identifier");
        check(copy.getString("title").equals("Backup test (copy)"), "duplicate title");
        File copyDir = new File(root, copyKey);
        check(Arrays.equals(base, Files.readAllBytes(new File(copyDir, "base.apk").toPath())), "duplicate package bytes");
        check(Files.readAllBytes(new File(copyDir, "drafts.json").toPath()).length == 2, "duplicate drafts");
        check(KEY.equals(new JSONObject(new String(Files.readAllBytes(new File(dir, "project.json").toPath()), StandardCharsets.UTF_8)).getString("key")), "original metadata unchanged");
        ProjectArchive.delete(root, copyKey);
        check(!copyDir.exists() && dir.isDirectory(), "deleting duplicate preserves original");
        JSONObject report = ProjectArchive.inspect(root, KEY);
        check(report.getBoolean("valid"), "project integrity report");
        check(report.getJSONObject("files").getJSONObject("base.apk").getLong("bytes") == base.length, "package length checked");
        check(report.getJSONObject("files").getJSONObject("base.apk").getString("sha256").length() == 64, "SHA-256 calculated");
        File invalidDrafts = new File(dir, "drafts.json");
        byte[] originalDrafts = Files.readAllBytes(invalidDrafts.toPath());
        Files.delete(invalidDrafts.toPath());
        Files.createSymbolicLink(invalidDrafts.toPath(), new File(dir, "base.apk").toPath());
        expect("symlinked drafts rejected by inspection", new Action() { public void run() throws Exception {
            ProjectArchive.inspect(root, KEY);
        }});
        expect("symlinked drafts rejected by duplication", new Action() { public void run() throws Exception {
            ProjectArchive.duplicate(root, KEY);
        }});
        Files.delete(invalidDrafts.toPath());
        write(invalidDrafts, originalDrafts);
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        ProjectArchive.export(root, KEY, backup);
        final byte[] bytes = backup.toByteArray();
        check(bytes.length > 0, "backup is not empty");
        final File restored = new File(temp, "restored");
        JSONObject meta = ProjectArchive.importInto(restored, new ByteArrayInputStream(bytes));
        check("Backup test".equals(meta.getString("title")), "metadata round trip");
        check(Arrays.equals(base, Files.readAllBytes(new File(new File(restored, KEY), "base.apk").toPath())), "base bytes round trip");
        check(new File(new File(restored, KEY), "project.json").isFile(), "metadata restored");
        expect("duplicate import rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(restored, new ByteArrayInputStream(bytes));
        }});
        ProjectArchive.delete(restored, KEY);
        check(!new File(restored, KEY).exists(), "delete removes project");
        ProjectArchive.importInto(restored, new ByteArrayInputStream(bytes));

        final Map<String, byte[]> mismatch = readZip(bytes);
        mismatch.put("backup.json", replaceKey(mismatch.get("backup.json"), OTHER));
        expect("metadata key mismatch rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(new File(temp, "mismatch"), new ByteArrayInputStream(writeZip(mismatch)));
        }});
        final Map<String, byte[]> tamper = readZip(bytes);
        byte[] modified = tamper.get("base.apk").clone(); modified[0] ^= 1;
        tamper.put("base.apk", modified);
        expect("tampered package rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(new File(temp, "tamper"), new ByteArrayInputStream(writeZip(tamper)));
        }});
        final byte[] header = "{}".getBytes(StandardCharsets.UTF_8);
        expect("traversal rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(new File(temp, "traversal"), new ByteArrayInputStream(rawZip(
                new String[]{"backup.json", "../evil"}, new byte[][]{header, new byte[]{1}})));
        }});
        expect("duplicate entry rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(new File(temp, "duplicate"), new ByteArrayInputStream(rawZip(
                new String[]{"backup.json", "backup.json"}, new byte[][]{header, header})));
        }});
        final Map<String, byte[]> onlyProject = new LinkedHashMap<>();
        onlyProject.put("project.json", header);
        expect("missing header rejected", new Action() { public void run() throws Exception {
            ProjectArchive.importInto(new File(temp, "missing"), new ByteArrayInputStream(writeZip(onlyProject)));
        }});
        expect("invalid delete key rejected", new Action() { public void run() throws Exception {
            ProjectArchive.delete(root, "../outside");
        }});
    }
    private static String projectJson(String key, String title, String tags) {
        return "{\"key\":\"" + key + "\",\"title\":\"" + title + "\",\"tags\":\"" + tags
            + "\",\"favorite\":false,\"archived\":false,\"created\":1,\"sample\":false,\"size\":4}";
    }
    private static byte[] replaceKey(byte[] json, String key) throws Exception {
        JSONObject object = new JSONObject(new String(json, StandardCharsets.UTF_8));
        object.put("key", key); return object.toString(2).getBytes(StandardCharsets.UTF_8);
    }
    private static Map<String, byte[]> readZip(byte[] bytes) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192]; int read;
                while ((read = zip.read(buffer)) != -1) out.write(buffer, 0, read);
                entries.put(entry.getName(), out.toByteArray());
            }
        }
        return entries;
    }
    private static byte[] writeZip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue()); zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
    /** Minimal raw ZIP writer that permits duplicate member names. */
    private static byte[] rawZip(String[] names, byte[][] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>(); List<Long> crcs = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            offsets.add(out.size()); CRC32 crc = new CRC32(); crc.update(data[i]); crcs.add(crc.getValue());
            byte[] name = names[i].getBytes(StandardCharsets.UTF_8);
            little(out, 0x04034b50L, 4); little(out, 20, 2); little(out, 0, 2);
            little(out, 0, 2); little(out, 0, 2); little(out, 0, 2);
            little(out, crc.getValue(), 4); little(out, data[i].length, 4);
            little(out, data[i].length, 4); little(out, name.length, 2); little(out, 0, 2);
            out.write(name); out.write(data[i]);
        }
        int centralStart = out.size();
        for (int i = 0; i < names.length; i++) {
            byte[] name = names[i].getBytes(StandardCharsets.UTF_8);
            little(out, 0x02014b50L, 4); little(out, 20, 2); little(out, 20, 2);
            little(out, 0, 2); little(out, 0, 2); little(out, 0, 2); little(out, 0, 2);
            little(out, crcs.get(i), 4); little(out, data[i].length, 4); little(out, data[i].length, 4);
            little(out, name.length, 2); little(out, 0, 2); little(out, 0, 2);
            little(out, 0, 2); little(out, 0, 2); little(out, 0, 4);
            little(out, offsets.get(i), 4); out.write(name);
        }
        int centralSize = out.size() - centralStart;
        little(out, 0x06054b50L, 4); little(out, 0, 2); little(out, 0, 2);
        little(out, names.length, 2); little(out, names.length, 2);
        little(out, centralSize, 4); little(out, centralStart, 4); little(out, 0, 2);
        return out.toByteArray();
    }
    private static void little(ByteArrayOutputStream out, long value, int count) {
        for (int i = 0; i < count; i++) out.write((int)((value >>> (8 * i)) & 0xff));
    }
    private static void write(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(data); }
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static void expect(String label, Action action) throws Exception {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("expected failure: " + label);
    }
    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}

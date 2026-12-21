package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import org.json.*;

/** Versioned backup for one App Mechanic private project directory. */
final class ProjectArchive {
    static final String FORMAT = "appmechanic.project/1";
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList("backup.json", "project.json", "base.apk", "drafts.json", "assets.bin"));
    private static final int MAX_BACKUP_JSON = 8192;
    private static final int MAX_PROJECT_JSON = 4096;
    private static final long MAX_DRAFTS = 2L * Archive.MB;
    private static final long MAX_ASSETS = 16L * Archive.MB + 65536L;
    private static final long MAX_TOTAL = (long) Archive.MAX + MAX_DRAFTS + MAX_ASSETS + MAX_BACKUP_JSON + MAX_PROJECT_JSON;

    private ProjectArchive() {}

    static JSONObject delete(File root, String key) throws Exception {
        File dir = project(root, key);
        deleteTree(dir);
        return new JSONObject().put("key", key).put("deleted", !dir.exists());
    }

    /** Read-only integrity inspection of a private project. Never changes its files. */
    static JSONObject inspect(File root, String key) throws Exception {
        File dir = project(root, key);
        File metadata = required(dir, "project.json");
        JSONObject project = parse(metadata, MAX_PROJECT_JSON);
        if (!key.equals(project.optString("key"))) throw new IOException("Project identity mismatch.");
        validateLabel(project);
        JSONObject files = new JSONObject();
        long total = 0;
        for (String name : Arrays.asList("base.apk", "drafts.json", "assets.bin")) {
            File file = new File(dir, name);
            if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                if ("base.apk".equals(name)) throw new IOException("Project package is missing.");
                continue;
            }
            if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                    || file.length() > limit(name)
                    || ("base.apk".equals(name) && file.length() == 0))
                throw new IOException("Invalid project file: " + name);
            total += file.length();
            files.put(name, new JSONObject().put("bytes", file.length()).put("sha256", sha256(file)));
        }
        return new JSONObject().put("key", key).put("title", project.getString("title"))
                .put("bytes", total).put("files", files)
                .put("metadataSha256", sha256(metadata)).put("valid", true);
    }

    /** Duplicates a private project without altering its source or exposing paths. */
    static JSONObject duplicate(File root, String key) throws Exception {
        File source = project(root, key);
        JSONObject original = parse(required(source, "project.json"), MAX_PROJECT_JSON);
        if (!key.equals(original.optString("key"))) throw new IOException("Project identity mismatch.");
        validateLabel(original);
        // Reject symlinks and oversized optional files before copying any data.
        inspect(root, key);
        String newKey = UUID.randomUUID().toString();
        File stage = new File(root, "." + newKey);
        File destination = new File(root, newKey);
        if (!stage.mkdir()) throw new IOException("Cannot stage project copy.");
        boolean moved = false;
        try {
            for (String name : Arrays.asList("base.apk", "drafts.json", "assets.bin")) {
                File from = new File(source, name);
                if (!Files.exists(from.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    if ("base.apk".equals(name)) throw new IOException("Missing package.");
                    continue;
                }
                if (!Files.isRegularFile(from.toPath(), LinkOption.NOFOLLOW_LINKS)
                        || from.length() > limit(name)) throw new IOException("Invalid project file: " + name);
                Files.copy(from.toPath(), new File(stage, name).toPath());
            }
            original.put("key", newKey).put("created", System.currentTimeMillis())
                    .put("archived", false).put("favorite", false);
            String title = original.optString("title");
            String suffix = " (copy)";
            original.put("title", title.substring(0, Math.min(title.length(), 64 - suffix.length())) + suffix);
            byte[] metadata = original.toString().getBytes(StandardCharsets.UTF_8);
            if (metadata.length > MAX_PROJECT_JSON) throw new IOException("Duplicated metadata is too large.");
            Files.write(new File(stage, "project.json").toPath(), metadata);
            try { Files.move(stage.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(stage.toPath(), destination.toPath()); }
            moved = true;
            return original;
        } finally {
            if (!moved) deleteTree(stage);
        }
    }

    /** The caller owns the supplied output stream. */
    static void export(File root, String key, OutputStream out) throws Exception {
        if (out == null) throw new IOException("Destination unavailable.");
        File dir = project(root, key);
        File projectFile = required(dir, "project.json");
        File base = required(dir, "base.apk");
        File drafts = new File(dir, "drafts.json");
        File assets = new File(dir, "assets.bin");
        if (projectFile.length() > MAX_PROJECT_JSON) throw new IOException("Project metadata is too large.");
        if (base.length() == 0 || base.length() > Archive.MAX) throw new IOException("Package copy is outside the size limit.");
        if (Files.isRegularFile(drafts.toPath(), LinkOption.NOFOLLOW_LINKS) && drafts.length() > MAX_DRAFTS) throw new IOException("Draft data exceeds 2 MiB.");
        if (Files.isRegularFile(assets.toPath(), LinkOption.NOFOLLOW_LINKS) && assets.length() > MAX_ASSETS) throw new IOException("Asset data exceeds the backup limit.");
        JSONObject project = parse(projectFile, MAX_PROJECT_JSON);
        if (!key.equals(project.optString("key")) || !UUID_PATTERN.matcher(key).matches()) throw new IOException("Project metadata does not match its directory.");
        validateLabel(project);
        JSONObject record = new JSONObject().put("format", FORMAT).put("key", key)
            .put("created", project.optLong("created", System.currentTimeMillis()))
            .put("baseSize", base.length()).put("projectSha256", sha256(projectFile))
            .put("baseSha256", sha256(base))
            .put("draftsSha256", drafts.isFile() ? sha256(drafts) : "")
            .put("assetsSha256", assets.isFile() ? sha256(assets) : "");
        byte[] header = record.toString(2).getBytes(StandardCharsets.UTF_8);
        if (header.length > MAX_BACKUP_JSON) throw new IOException("Backup header is too large.");
        try (ZipOutputStream zip = new ZipOutputStream(new NonClosingOutput(out))) {
            put(zip, "backup.json", header);
            putFile(zip, projectFile, "project.json", false, MAX_PROJECT_JSON);
            putFile(zip, drafts, "drafts.json", false, MAX_DRAFTS);
            putFile(zip, assets, "assets.bin", false, MAX_ASSETS);
            putFile(zip, base, "base.apk", true, Archive.MAX);
        }
    }

    /** The caller owns the supplied input stream. */
    static JSONObject importInto(File root, InputStream input) throws Exception {
        if (input == null) throw new IOException("No backup selected.");
        if (root == null) throw new IOException("Private workspace unavailable.");
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Private workspace unavailable.");
        File stage = new File(root, ".import-" + UUID.randomUUID());
        if (!stage.mkdirs()) throw new IOException("Cannot stage the backup.");
        boolean moved = false;
        try {
            Set<String> seen = new HashSet<>();
            long total = 0;
            try (ZipInputStream zip = new ZipInputStream(new NonClosingInput(input))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (name == null || name.endsWith("/") || !ALLOWED.contains(name) || !seen.add(name))
                        throw new IOException("Unsupported backup entry: " + name);
                    if (entry.getSize() > limit(name)) throw new IOException("Backup entry exceeds its size limit: " + name);
                    File target = new File(stage, name);
                    long count;
                    try (OutputStream dest = new BufferedOutputStream(new FileOutputStream(target))) {
                        count = copy(zip, dest, limit(name));
                    }
                    total += count;
                    if (total > MAX_TOTAL) throw new IOException("Backup exceeds the size limit.");
                }
            }
            JSONObject record = parse(required(stage, "backup.json"), MAX_BACKUP_JSON);
            if (!FORMAT.equals(record.optString("format"))) throw new IOException("Unsupported backup format.");
            File projectFile = required(stage, "project.json");
            JSONObject project = parse(projectFile, MAX_PROJECT_JSON);
            String key = project.optString("key");
            if (!UUID_PATTERN.matcher(key).matches() || !key.equals(record.optString("key")))
                throw new IOException("Backup identity does not match its metadata.");
            validateLabel(project);
            File base = required(stage, "base.apk");
            if (base.length() == 0 || base.length() > Archive.MAX) throw new IOException("Backup package is outside the size limit.");
            if (record.has("baseSize") && record.optLong("baseSize", -1) != base.length())
                throw new IOException("Backup package size does not match its metadata.");
            if (!sha256(projectFile).equals(record.optString("projectSha256"))) throw new IOException("Backup integrity check failed: project.json");
            if (!sha256(base).equals(record.optString("baseSha256"))) throw new IOException("Backup integrity check failed: base.apk");
            verifyOptional(stage, "drafts.json", record.optString("draftsSha256"));
            verifyOptional(stage, "assets.bin", record.optString("assetsSha256"));
            File target = new File(root, key);
            if (target.exists()) throw new IOException("A project with this identifier already exists.");
            try { Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(stage.toPath(), target.toPath()); }
            moved = true;
            return project;
        } finally {
            if (!moved) try { deleteTree(stage); } catch (IOException ignored) {}
        }
    }

    private static void validateLabel(JSONObject project) throws IOException {
        String title = project.optString("title", "").trim();
        String tags = project.optString("tags", "").trim();
        if (title.isEmpty() || title.length() > 64 || tags.length() > 100)
            throw new IOException("Project metadata has an invalid name or tags.");
    }
    private static JSONObject parse(File file, int limit) throws Exception {
        if (file.length() > limit) throw new IOException("Metadata file is too large: " + file.getName());
        return new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }
    private static File project(File root, String key) throws IOException {
        if (root == null) throw new IOException("Private workspace unavailable.");
        if (key == null || !UUID_PATTERN.matcher(key).matches()) throw new IOException("Invalid project identifier.");
        File dir = new File(root, key);
        if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Project unavailable.");
        return dir;
    }
    private static File required(File dir, String name) throws IOException {
        File file = new File(dir, name);
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Project is missing or has unsafe " + name + ".");
        return file;
    }
    private static long limit(String name) {
        switch (name) {
            case "backup.json": return MAX_BACKUP_JSON;
            case "project.json": return MAX_PROJECT_JSON;
            case "drafts.json": return MAX_DRAFTS;
            case "assets.bin": return MAX_ASSETS;
            case "base.apk": return Archive.MAX;
            default: throw new IllegalArgumentException(name);
        }
    }
    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(data); zip.closeEntry();
    }
    private static void putFile(ZipOutputStream zip, File file, String name, boolean stored, long limit) throws IOException {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unsafe backup entry: " + name);
        if (file.length() > limit) throw new IOException("Entry exceeds its size limit: " + name);
        ZipEntry entry = new ZipEntry(name);
        if (stored) {
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(file.length());
            entry.setCompressedSize(file.length());
            entry.setCrc(crc(file));
        }
        zip.putNextEntry(entry);
        try (InputStream in = new FileInputStream(file)) { copy(in, zip, limit); }
        zip.closeEntry();
    }
    private static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[32768]; long total = 0; int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > limit) throw new IOException("Backup entry exceeds its size limit.");
            out.write(buffer, 0, read);
        }
        return total;
    }
    private static long crc(File file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32768]; int read;
            while ((read = in.read(buffer)) != -1) crc.update(buffer, 0, read);
        }
        return crc.getValue();
    }
    private static void verifyOptional(File stage, String name, String expected) throws Exception {
        File file = new File(stage, name);
        if (file.isFile()) {
            if (expected == null || expected.isEmpty() || !sha256(file).equals(expected))
                throw new IOException("Backup integrity check failed: " + name);
        } else if (expected != null && !expected.isEmpty()) throw new IOException("Backup is missing " + name + ".");
    }
    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32768]; int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder hex = new StringBuilder();
        for (byte value : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", value));
        return hex.toString();
    }
    /** Never follow a symbolic link when recursively deleting project data. */
    private static void deleteTree(File file) throws IOException {
        Path path = file.toPath();
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isSymbolicLink(path)) throw new IOException("Refusing to delete a symbolic link.");
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot read " + file.getName());
            for (File child : children) deleteTree(child);
        }
        Files.delete(path);
    }
    private static final class NonClosingInput extends FilterInputStream {
        NonClosingInput(InputStream in) { super(in); }
        @Override public void close() {}
    }
    private static final class NonClosingOutput extends FilterOutputStream {
        NonClosingOutput(OutputStream out) { super(out); }
        @Override public void close() throws IOException { flush(); }
    }
}

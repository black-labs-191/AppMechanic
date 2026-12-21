package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import org.json.*;

/** Offline tests for crash cleanup of staging directories and temporary files. */
public final class ProjectVaultCleanupTest {
    private static final String KEY = "11111111-1111-1111-1111-111111111111";
    private static final String STALE_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String STALE_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String FRESH = "cccccccc-cccc-cccc-cccc-cccccccccccc";
    private static final long HOUR = 60L * 60 * 1000;

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("appmechanic-cleanup");
        try { stagingAndProjects(temp.resolve("a")); symlinks(temp.resolve("b")); failures(temp.resolve("c")); }
        finally { delete(temp); }
        System.out.println("ProjectVaultCleanupTest passed");
    }

    private static void stagingAndProjects(Path root) throws Exception {
        Path project = Files.createDirectories(root.resolve(KEY));
        write(project.resolve("project.json"), "{}"); write(project.resolve("base.apk"), "apk");
        write(project.resolve("label.tmp"), "stale label"); age(project.resolve("label.tmp"), 3);
        Path freshProject = Files.createDirectories(root.resolve(STALE_B));
        write(freshProject.resolve("label.tmp"), "fresh label");
        Path importStage = Files.createDirectories(root.resolve(".import-" + STALE_A).resolve("nested"));
        write(importStage.resolve("base.apk"), "partial"); age(root.resolve(".import-" + STALE_A), 3);
        Path saveStage = Files.createDirectories(root.resolve("." + STALE_B));
        write(saveStage.resolve("assets.bin"), "partial"); age(saveStage, 3);
        Path freshStage = Files.createDirectories(root.resolve(".import-" + FRESH));
        write(freshStage.resolve("base.apk"), "in progress");
        Path foreign = Files.createDirectories(root.resolve(".git")); age(foreign, 3);
        Path badSuffix = Files.createDirectories(root.resolve(".import-not-a-uuid")); age(badSuffix, 3);
        Path hiddenFile = root.resolve(".keep"); write(hiddenFile, "x"); age(hiddenFile, 3);

        JSONObject result = new ProjectVault(root.toFile()).cleanup();
        check(result.getInt("removed") == 3, "removed count " + result);
        check(result.getJSONArray("failed").length() == 0, "no failures");
        check(!Files.exists(root.resolve(".import-" + STALE_A)), "stale import staging removed with contents");
        check(!Files.exists(saveStage), "stale save staging removed");
        check(Files.exists(freshStage), "fresh staging kept");
        check(Files.exists(foreign) && Files.exists(badSuffix) && Files.exists(hiddenFile), "unknown hidden entries kept");
        check(Files.exists(project.resolve("project.json")) && Files.exists(project.resolve("base.apk")), "project files kept");
        check(!Files.exists(project.resolve("label.tmp")), "stale label.tmp removed");
        check(Files.exists(freshProject.resolve("label.tmp")), "fresh label.tmp kept");
        check(new ProjectVault(root.resolve("missing").toFile()).cleanup().getInt("removed") == 0, "missing root is harmless");
    }

    private static void symlinks(Path root) throws Exception {
        Path outside = Files.createDirectories(root.resolveSibling("outside"));
        Path secret = outside.resolve("secret.txt"); write(secret, "keep me");
        Path project = Files.createDirectories(root.resolve(KEY));
        Path stage = Files.createDirectories(root.resolve(".import-" + STALE_A));
        Files.createSymbolicLink(stage.resolve("link-dir"), outside);
        Files.createSymbolicLink(stage.resolve("link-file"), secret);
        age(stage, 3);
        Path rootLink = root.resolve("." + STALE_B);
        Files.createSymbolicLink(rootLink, outside); ageLink(rootLink, 3);
        Path labelLink = project.resolve("label.tmp");
        Files.createSymbolicLink(labelLink, secret); ageLink(labelLink, 3);
        Path freshLink = root.resolve(".import-" + FRESH);
        Files.createSymbolicLink(freshLink, outside);

        JSONObject result = new ProjectVault(root.toFile()).cleanup();
        check(result.getJSONArray("failed").length() == 0, "symlink cleanup failures: " + result);
        check(result.getInt("removed") == 3, "symlink removed count " + result);
        check(!Files.exists(stage, LinkOption.NOFOLLOW_LINKS), "staging with symlink children removed");
        check(!Files.exists(rootLink, LinkOption.NOFOLLOW_LINKS), "stale symlink entry unlinked");
        check(!Files.exists(labelLink, LinkOption.NOFOLLOW_LINKS), "label.tmp symlink unlinked");
        check(Files.exists(freshLink, LinkOption.NOFOLLOW_LINKS), "fresh symlink entry untouched");
        check(Files.exists(secret) && "keep me".equals(read(secret)), "symlink target never touched");
        check(Files.isDirectory(outside), "symlinked directory survives");
    }

    private static void failures(Path root) throws Exception {
        Path stage = Files.createDirectories(root.resolve(".import-" + STALE_A)); age(stage, 3);
        Path other = Files.createDirectories(root.resolve("." + STALE_B)); age(other, 3);
        ProjectVault.Remover failing = path -> {
            if (path.getFileName().toString().contains(STALE_A)) throw new IOException("simulated failure");
            ProjectVault.Remover real = p -> { Files.delete(p); };
            real.remove(path);
        };
        JSONObject result = new ProjectVault(root.toFile(), failing).cleanup();
        check(result.getInt("removed") == 1, "only the successful removal is counted: " + result);
        check(result.getJSONArray("failed").length() == 1
                && result.getJSONArray("failed").getString(0).contains("simulated failure"), "failure reported: " + result);
        check(Files.exists(stage), "failed removal leaves the entry in place");
        check(!Files.exists(other), "other entries are still cleaned after a failure");
        Path file = Files.createTempFile("not-a-dir", ".tmp");
        try { check(new ProjectVault(file.toFile()).cleanup().getInt("removed") == 0, "file as root is harmless"); }
        finally { Files.deleteIfExists(file); }
    }

    private static void age(Path path, int hours) throws IOException {
        Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis() - hours * HOUR));
    }
    private static void ageLink(Path link, int hours) throws IOException {
        Files.getFileAttributeView(link, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                .setTimes(FileTime.fromMillis(System.currentTimeMillis() - hours * HOUR), null, null);
    }
    private static void write(Path path, String text) throws IOException {
        Files.write(path, text.getBytes(StandardCharsets.UTF_8));
    }
    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static void delete(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) { Files.delete(path); return; }
        if (Files.isDirectory(path)) try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
            for (Path child : children) delete(child);
        }
        Files.deleteIfExists(path);
    }
}

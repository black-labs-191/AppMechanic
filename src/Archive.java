package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Archive names are data. Never resolve a ZIP path on the filesystem. */
final class Archive implements Closeable {
    static final int MB = 1024 * 1024;
    static final int TEXT = 256 * 1024;
    static final int IMAGE = 4 * MB;
    static final int MAX = 512 * MB;
    final Map<String, ZipEntry> entries = new TreeMap<>();
    final Map<String, byte[]> edits = new LinkedHashMap<>();
    private final ZipFile zip;
    boolean wrapped;

    Archive(File file) throws IOException {this(file,false);}

    Archive(File file,boolean splitSet) throws IOException {
        zip = new ZipFile(file);
        try {
            int count = 0, names = 0;
            Enumeration<? extends ZipEntry> items = zip.entries();
            while (items.hasMoreElements()) {
                ZipEntry item = items.nextElement();
                String path = item.getName();
                names += path.length();
                if (++count > 60000 || names > 4000000 || path.length() > 1024)
                    throw new IOException("Package index is too large.");
                if (item.isDirectory()) continue;
                if (path.isEmpty() || path.contains("\\") || path.contains(":") ||
                        path.matches(".*[\\p{Cntrl}].*") || path.indexOf('\n') >= 0 ||
                        path.indexOf('\r') >= 0 || item.getSize() < 0)
                    throw new IOException("Unsupported archive path.");
                for (String part : path.split("/", -1))
                    if (part.isEmpty() || part.equals(".") || part.equals(".."))
                        throw new IOException("Unsafe archive path.");
                if (entries.put(path, item) != null) throw new IOException("Duplicate file.");
            }
            if(splitSet){
                entries.entrySet().removeIf(e->!e.getKey().toLowerCase(Locale.ROOT).endsWith(".apk"));
                if(entries.isEmpty()||entries.size()>512)throw new IOException("Choose an unencrypted ZIP set containing 1–512 APK entries.");
                for(ZipEntry e:entries.values())if(e.getSize()>MAX||e.getSize()==0)
                    throw new IOException("Each APK must be nonempty and at most 512 MiB.");
                return;
            }
            if (!entries.containsKey("AndroidManifest.xml")) {
                String prefix = null;
                for (String path : entries.keySet()) {
                    if (!path.endsWith("/AndroidManifest.xml")) continue;
                    if (prefix != null) throw new IOException("Select a ZIP containing one Android package.");
                    prefix = path.substring(0, path.lastIndexOf('/')+1);
                }
                if (prefix == null) throw new IOException("Choose an APK or ZIP with an Android manifest.");
                Map<String,ZipEntry> normalized = new TreeMap<>();
                for (Map.Entry<String,ZipEntry> e : entries.entrySet())
                    if (e.getKey().startsWith(prefix)) normalized.put(e.getKey().substring(prefix.length()), e.getValue());
                entries.clear();
                entries.putAll(normalized);
                wrapped = true;
            }
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    static int copy(InputStream in, OutputStream out, int limit) throws IOException {
        return copy(in, out, limit, null);
    }

    static int copy(InputStream in, OutputStream out, int limit, java.util.function.IntConsumer progress) throws IOException {
        int checkpoint = 4 * MB;
        byte[] buf = new byte[32768];
        int total = 0, n;
        while ((n = in.read(buf)) != -1) {
            if (n > limit - total) throw new IOException("File exceeds the size limit.");
            out.write(buf, 0, n);
            total += n;
            if (progress != null && total >= checkpoint) {
                progress.accept(total);
                checkpoint += 4 * MB;
            }
        }
        return total;
    }

    static String kind(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".9.png")) return "binary";
        if (p.matches(".*\\.(png|jpg|jpeg|webp)")) return "image";
        if (p.matches(".*\\.(txt|json|md|csv|css|properties|xml|yaml|yml|html|htm|svg|js|ini)"))
            return "text";
        return "binary";
    }

    static boolean editable(String path) {
        return path.startsWith("assets/") && !kind(path).equals("binary");
    }

    int write(String path, OutputStream out, int limit, boolean original) throws IOException {
        ZipEntry entry = entries.get(path);
        if (entry == null) throw new IOException("Unknown file.");
        if (!original && edits.containsKey(path)) {
            byte[] bytes = edits.get(path);
            if (bytes.length > limit) throw new IOException("Edit too large.");
            out.write(bytes);
            return bytes.length;
        }
        if (entry.getSize() > limit) throw new IOException("File is too large for this operation.");
        try (InputStream in = zip.getInputStream(entry)) {
            int n = copy(in, out, limit);
            if (n != entry.getSize()) throw new IOException("Unexpected file size.");
            return n;
        }
    }

    byte[] read(String path, int limit, boolean original) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(path, out, limit, original);
        return out.toByteArray();
    }

    static String text(byte[] bytes) throws IOException {
        String value = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (value.indexOf(0) >= 0) throw new IOException("Compiled or binary content.");
        return value;
    }

    // Literal matches in small plain-text assets only. Bound work on compressed input.
    List<String> search(String query) throws IOException {
        String term = query.trim().toLowerCase(Locale.ROOT);
        if (term.isEmpty() || term.length() > 100) throw new IOException("Use 1–100 characters.");
        List<String> matches = new ArrayList<>();
        long budget = 32 * MB;
        for (Map.Entry<String, ZipEntry> item : entries.entrySet()) {
            String path = item.getKey();
            if (!editable(path) || !kind(path).equals("text") || item.getValue().getSize() > TEXT) continue;
            budget -= edits.containsKey(path) ? edits.get(path).length : item.getValue().getSize();
            if (budget < 0) throw new IOException("Search exceeds 32 MiB of text. Filter by filename instead.");
            byte[] bytes = read(path, TEXT, false);
            String value;
            try { value = text(bytes); }
            catch (IOException binary) { continue; }
            if (value.toLowerCase(Locale.ROOT).contains(term)) matches.add(path);
        }
        return matches;
    }

    void save(String path, byte[] data) throws IOException {
        if (!entries.containsKey(path) || !editable(path)) throw new IOException("Read-only file.");
        int limit = kind(path).equals("text") ? TEXT : IMAGE;
        if (data.length > limit) throw new IOException("Replacement too large.");
        byte[] before = read(path, limit, true);
        if (limit == TEXT) {
            text(before);
            text(data);
        }
        int total = data.length;
        for (Map.Entry<String, byte[]> e : edits.entrySet())
            if (!e.getKey().equals(path)) total += e.getValue().length;
        if (total > 16 * MB) throw new IOException("Export your edits first. Session limit is 16 MiB.");
        if (Arrays.equals(before, data)) edits.remove(path);
        else edits.put(path, data);
    }

    void export(OutputStream stream, boolean changesOnly) throws IOException {
        if (changesOnly && edits.isEmpty()) throw new IOException("No edits to export.");
        int remaining = MAX;
        try (ZipOutputStream out = new ZipOutputStream(stream)) {
            for (String path : entries.keySet()) {
                if (!path.startsWith("assets/") || (changesOnly && !edits.containsKey(path))) continue;
                out.putNextEntry(new ZipEntry(path));
                remaining -= write(path, out, remaining, false);
                out.closeEntry();
            }
        }
    }

    public void close() throws IOException { zip.close(); }
}

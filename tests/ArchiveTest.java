package com.blacklabs.appmechanic;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

public class ArchiveTest {
    static int checks;
    interface Task { void run() throws Exception; }
    static void mustFail(Task t) throws Exception {
        try { t.run(); throw new AssertionError("Unexpected success"); }
        catch (IOException expected) { checks++; }
    }
    static void check(boolean pass) {
        if (!pass) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }
    static File fixture(String path) throws IOException {
        File file = File.createTempFile("archive", ".apk");
        file.deleteOnExit();
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.putNextEntry(new ZipEntry(path));
            zip.write(new byte[]{0, 1, 2});
        }
        return file;
    }
    public static void main(String[] args) throws Exception {
        String path = "assets/studio.json";
        try (Archive a = new Archive(new File("out/AppMechanic.apk"))) {
            check(a.entries.containsKey("classes.dex"));
            check(a.search("WELCOME").contains(path));
            byte[] original = a.read(path, Archive.TEXT, true);
            JSONObject config = new JSONObject(Archive.text(original));
            config.put("showWelcomePopup", false);
            config.put("title", "Testing 🐳");
            byte[] changed = config.toString().getBytes("UTF-8");
            a.save(path, changed);
            check(Arrays.equals(a.read(path, Archive.TEXT, false), changed));
            check(Arrays.equals(a.read(path, Archive.TEXT, true), original));
            check(a.search("🐳").contains(path));
            mustFail(() -> a.save("classes.dex", changed));
            mustFail(() -> a.save("assets/unknown.txt", changed));
            mustFail(() -> a.save(path, new byte[Archive.TEXT+1]));
            mustFail(() -> a.read(path, 2, true));
            for (boolean only : new boolean[]{true, false}) {
                ByteArrayOutputStream zip = new ByteArrayOutputStream();
                a.export(zip, only);
                Set<String> seen = new HashSet<>();
                try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip.toByteArray()))) {
                    ZipEntry entry;
                    while ((entry = in.getNextEntry()) != null) {
                        check(entry.getName().startsWith("assets/"));
                        seen.add(entry.getName());
                        if (entry.getName().equals(path)) {
                            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                            Archive.copy(in, buffer, Archive.TEXT);
                            check(Arrays.equals(changed, buffer.toByteArray()));
                        }
                    }
                }
                check(seen.contains(path) && (only ? seen.size()==1 : seen.size()>1));
            }
            a.save(path, original);
            check(a.edits.isEmpty());
            mustFail(() -> a.export(new ByteArrayOutputStream(), true));
        }
        for (String pathName : new String[]{"assets/../bad", "/root", "assets//a", "assets/evil\\file", "assets/./name"})
            mustFail(() -> new Archive(fixture(pathName)).close());
        try (Archive a = new Archive(fixture("assets/binary.txt"))) {
            mustFail(() -> a.save("assets/binary.txt", new byte[1]));
        }
        mustFail(() -> Archive.text(new byte[]{(byte)0xff}));
        JSONObject response = new JSONObject("{status:completed,output:[{type:reasoning},{type:message,content:[{type:output_text,text:'Hello'}]}]}");
        check(Assistant.parse(response).equals("Hello"));
        mustFail(() -> Assistant.parse(response.put("status","incomplete")));
        mustFail(() -> Assistant.parse(new JSONObject("{status:completed,output:[{type:message,content:[{type:refusal}]}]}")));
        System.out.println(checks + " archive and AI response checks passed");
    }
}

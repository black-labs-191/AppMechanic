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
    static void projectChecks() throws Exception {
        File folder = java.nio.file.Files.createTempDirectory("vault").toFile();
        ProjectVault vault = new ProjectVault(folder);
        File source = new File("out/AppMechanic.apk");
        String path = "assets/studio.json";
        JSONObject req = new JSONObject().put("title","Project one").put("tags","test")
                .put("drafts",new JSONArray().put(new JSONObject().put("name","dialog")));
        byte[] saved = "{ }".getBytes("UTF-8");
        try (Archive a = new Archive(source)) {
            a.save(path,saved);
            JSONObject row = vault.save(source,a,req);
            String key = row.getString("key");
            check(!source.equals(vault.source(key)));
            check(vault.list().length()==1);
            mustFail(() -> vault.source("../unsafe"));
            mustFail(() -> vault.save(source,a,req.put("title"," ")));
            check(vault.list().length()==1);
            vault.edit(req.put("key",key).put("favorite",true).put("title","Copy").put("archived",true));
            JSONObject meta = vault.list().getJSONObject(0);
            check(meta.getBoolean("archived") && meta.getBoolean("favorite"));
            a.save(path,"{}".getBytes("UTF-8"));
            check(!vault.save(source,a,req).getString("key").equals(key));
            try (Archive fresh = new Archive(vault.source(key))) {
                JSONObject result = new JSONObject();
                vault.restore(key,fresh,result);
                check(Arrays.equals(fresh.read(path,Archive.TEXT,false),saved));
                check(Arrays.equals(fresh.read(path,Archive.TEXT,true),a.read(path,Archive.TEXT,true)));
                check(result.getString("title").equals("Copy") && result.getJSONArray("drafts").length()==1);
                check(result.getJSONObject("sizes").getInt(path)==saved.length);
                java.nio.file.Files.write(new File(folder,key+"/assets.bin").toPath(),new byte[]{-1,-1,-1,-1});
                mustFail(() -> vault.restore(key,fresh,result));
            }
        }
    }
    public static void main(String[] args) throws Exception {
        projectChecks();
        List<Integer> progress = new ArrayList<>();
        int length = 4*Archive.MB+1;
        check(Archive.copy(new ByteArrayInputStream(new byte[length]),new ByteArrayOutputStream(),length,progress::add)==length);
        check(progress.equals(Arrays.asList(4*Archive.MB)));
        mustFail(() -> Archive.copy(new ByteArrayInputStream(new byte[9]),new ByteArrayOutputStream(),8,progress::add));
        String path = "assets/studio.json";
        try (Archive a = new Archive(new File("out/AppMechanic.apk"))) {
            check(a.entries.containsKey("classes.dex"));
            VisualIndex index = new VisualIndex(a);
            check(index.manifest(a).getString("name").equals("com.blacklabs.appmechanic"));
            check(index.layouts.containsValue("welcome_dialog"));
            check(index.find(a,"WELCOME TO").length()==1);
            check(index.find(a,"not a sample string").length()==0);
            String layout = index.layouts.keySet().iterator().next();
            JSONArray controls = index.screen(a, layout);
            check(controls.length() == 4);
            check(controls.getJSONObject(0).getString("label").equals("Welcome to Studio"));
            check(controls.getJSONObject(2).getString("kind").equals("switch"));
            mustFail(() -> index.screen(a, "classes.dex"));
            File wrapped = File.createTempFile("wrapped", ".zip");
            wrapped.deleteOnExit();
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(wrapped))) {
                for (String name : a.entries.keySet()) {
                    out.putNextEntry(new ZipEntry("Package/" + name));
                    a.write(name, out, Archive.MAX, true);
                }
            }
            try (Archive nested = new Archive(wrapped)) {
                check(nested.wrapped && nested.entries.keySet().equals(a.entries.keySet()));
                VisualIndex nestedIndex = new VisualIndex(nested);
                check(nestedIndex.manifest(nested).getString("name").equals("com.blacklabs.appmechanic"));
                check(nestedIndex.screen(nested,layout).length()==4);
                check(Arrays.equals(nested.read(path,Archive.TEXT,true),a.read(path,Archive.TEXT,true)));
            }
            try (Archive bad = new Archive(fixture("res/layout/bad.xml"))) {
                VisualIndex invalid = new VisualIndex(bad);
                mustFail(() -> invalid.screen(bad,"res/layout/bad.xml"));
                mustFail(() -> invalid.manifest(bad));
            }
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
        JSONObject base=new JSONObject().put("instructions","rules").put("input","text").put("model","model-a");
        for(Provider provider:Provider.values()){
            check(provider.endpoint("model-a","https://example.org/v1/chat/completions").getScheme().equals("https"));
            check(Provider.choose(new JSONObject().put("provider",provider.label))==provider);
            check(provider.payload(base).toString().contains("rules"));
        }
        check(Provider.CLAUDE.result(new JSONObject("{stop_reason:end_turn,content:[{type:text,text:proposal}]}")).equals("proposal"));
        check(Provider.GEMINI.result(new JSONObject("{candidates:[{finishReason:STOP,content:{parts:[{text:proposal}]}}]}")).equals("proposal"));
        mustFail(() -> Provider.GEMINI.endpoint("x/../other",""));
        mustFail(() -> Provider.CUSTOM.endpoint("model","http://example.org/local"));
        mustFail(() -> Provider.CUSTOM.endpoint("model","https://name@example.org/path"));
        mustFail(() -> Provider.choose(new JSONObject().put("provider","unknown")));
        mustFail(() -> Provider.CLAUDE.result(new JSONObject("{stop_reason:max_tokens}")));
        mustFail(() -> Provider.GEMINI.result(new JSONObject("{candidates:[{finishReason:SAFETY}]}")));
        JSONObject response = new JSONObject("{status:completed,output:[{type:reasoning},{type:message,content:[{type:output_text,text:'Hello'}]}]}");
        check(Assistant.parseChat(new JSONObject("{choices:[{finish_reason:stop,message:{content:'Done'}}]}")).equals("Done"));
        mustFail(() -> Assistant.parseChat(new JSONObject("{choices:[{finish_reason:length}]}")));
        check(Assistant.parse(response).equals("Hello"));
        mustFail(() -> Assistant.parse(response.put("status","incomplete")));
        mustFail(() -> Assistant.parse(new JSONObject("{status:completed,output:[{type:message,content:[{type:refusal}]}]}")));
        System.out.println(checks + " archive and AI response checks passed");
    }
}

package com.blacklabs.appmechanic;

import java.io.File;
import java.util.Base64;
import org.json.*;

// The browser preview is generated only from the APK built in this checkout.
public final class Sample {
    public static void main(String[] args) throws Exception {
        File file = new File("out/AppMechanic.apk");
        try (Archive a = new Archive(file)) {
            VisualIndex index = new VisualIndex(a);
            JSONObject metadata = index.manifest(a);
            if (!"com.blacklabs.appmechanic".equals(metadata.getString("name")))
                throw new IllegalStateException("Build AppMechanic before creating its preview");
            JSONArray files = new JSONArray();
            JSONObject contents = new JSONObject(), layouts = new JSONObject();
            for (String path : a.entries.keySet()) {
                byte[] data = a.read(path, Archive.IMAGE, true);
                files.put(new JSONArray().put(path).put(data.length).put(Archive.kind(path))
                        .put(Archive.editable(path) && Archive.kind(path).equals("text")));
                contents.put(path,Base64.getEncoder().encodeToString(data));
            }
            for (String path : index.layouts.keySet()) layouts.put(path,index.screen(a,path));
            metadata.put("sample",true).put("size",file.length()).put("layouts",index.list()).put("files",files);
            System.out.print(new JSONObject().put("metadata",metadata).put("layouts",layouts).put("contents",contents));
        }
    }
}

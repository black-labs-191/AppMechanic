package com.blacklabs.appmechanic;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Reads only string pools, layout references and view labels. Never instantiates app classes. */
final class VisualIndex {
    final Map<String,String> layouts = new TreeMap<>();
    private final Map<Integer,String> labels = new HashMap<>();
    private final Map<Integer,String> ids = new HashMap<>();
    private int chars, scanned;

    private static int u16(ByteBuffer b, int offset) {
        return b.getShort(offset) & 65535;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Malformed resource");
    }

    private static ByteBuffer chunk(ByteBuffer source, int offset) {
        require(offset >= 0 && offset <= source.limit() - 8);
        int size = source.getInt(offset + 4), header = u16(source, offset + 2);
        require(header >= 8 && size >= header && size <= source.limit() - offset);
        ByteBuffer slice = source.duplicate();
        slice.position(offset);
        slice.limit(offset + size);
        return slice.slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    private static ByteBuffer root(byte[] data, int type) {
        ByteBuffer b = chunk(ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN), 0);
        require(u16(b, 0) == type);
        return b;
    }

    private static String string(ByteBuffer pool, int index) {
        if (pool == null || index < 0 || index >= pool.getInt(8) || index >= pool.limit()/4) return "";
        int start = pool.getInt(20);
        int offset = pool.getInt(u16(pool, 2) + 4*index);
        require(start >= 0 && offset >= 0 && offset < pool.limit()-start);
        int p = start + offset, n;
        boolean utf8 = (pool.getInt(16) & 256) != 0;
        if (utf8) {
            p += pool.get(p) < 0 ? 2 : 1;
            n = pool.get(p++) & 255;
            if (n >= 128) n = ((n & 127)<<8) | (pool.get(p++) & 255);
        } else {
            n = u16(pool, p) * 2;
            p += 2;
        }
        if (n > 4096) return "";
        require(n <= pool.limit() - p);
        return new String(pool.array(), pool.arrayOffset()+p, n,
                utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
    }

    VisualIndex(Archive archive) {
        if (archive.entries.containsKey("resources.arsc")) {
            try {
                ByteBuffer table = root(archive.read("resources.arsc", 24 * Archive.MB, true), 2);
                ByteBuffer values = null;
                for (int p = u16(table, 2); p < table.limit();) {
                    ByteBuffer child = chunk(table, p);
                    if (u16(child, 0) == 1) values = child;
                    if (u16(child, 0) == 512 && values != null) readPackage(child, values, archive);
                    p += child.limit();
                }
            } catch (IOException | RuntimeException unsupported) {
                // Retain usable layouts when a table is incomplete or unsupported.
            }
        }
        for (String name : archive.entries.keySet()) {
            if (layouts.size() >= 4096) break;
            if (name.startsWith("res/layout") && name.endsWith(".xml") && !layouts.containsKey(name))
                layouts.put(name, name.substring(name.lastIndexOf('/')+1, name.length()-4));
        }
    }

    private void readPackage(ByteBuffer pkg, ByteBuffer values, Archive archive) {
        ByteBuffer types = chunk(pkg, pkg.getInt(268)), keys = chunk(pkg, pkg.getInt(276));
        int packageId = pkg.getInt(8) << 24;
        int bias = u16(pkg, 2) >= 288 ? pkg.getInt(284) : 0;
        for (int p = u16(pkg, 2); p < pkg.limit();) {
            ByteBuffer t = chunk(pkg, p);
            p += t.limit();
            if (u16(t, 0) != 513) continue;
            int typeId = t.get(8) & 255, flags = t.get(9);
            String type = string(types, typeId-1);
            if (!type.equals("layout") && !type.equals("string") && !type.equals("id")) continue;
            int count = t.getInt(12), start = t.getInt(16), h = u16(t, 2);
            require(count >= 0 && count <= 65536 && start >= h && start <= t.limit());
            boolean fallback = t.get(28) != 0 || t.get(29) != 0;
            for (int i = 0; i < count; i++) {
                require(++scanned <= 2000000);
                int offset, index = i;
                if ((flags & 1) != 0) {
                    index = u16(t, h+i*4);
                    offset = u16(t, h+i*4+2)*4;
                } else if ((flags & 2) != 0) {
                    offset = u16(t, h+i*2);
                    if (offset == 65535) continue;
                    offset *= 4;
                } else offset = t.getInt(h+i*4);
                if (offset == -1) continue;
                require(offset >= 0 && offset <= t.limit()-start-8);
                int at = start+offset, entryFlags = u16(t, at+2);
                if ((entryFlags & 1) != 0) continue;
                boolean compact = (entryFlags & 8) != 0;
                int key = compact ? u16(t, at) : t.getInt(at+4);
                int id = packageId | ((typeId+bias)<<16) | index;
                if (type.equals("id")) {
                    String value = string(keys, key);
                    if (value.length() <= 128 && ids.size()<30000) ids.put(id,value);
                    continue;
                }
                if (fallback && labels.containsKey(id)) continue;
                int val = compact ? at : at + u16(t,at);
                if (t.get(val+3) != 3) continue;
                String value = string(values, t.getInt(val+4));
                if (type.equals("layout")) {
                    String name = string(keys,key);
                    if (value.startsWith("res/") && value.endsWith(".xml") && archive.entries.containsKey(value)
                            && layouts.size()<4096 && name.length()<180) layouts.put(value, name);
                } else if (value.length() <= 512 && !value.isEmpty()) {
                    chars += value.length();
                    require(chars <= 2000000 && labels.size()<50000);
                    labels.put(id,value);
                }
            }
        }
    }

    private interface Visitor {
        void start(String tag, Map<String,String> attrs, int depth) throws JSONException, IOException;
    }

    private void parse(byte[] data, Visitor visitor) throws IOException, JSONException {
        try {
            ByteBuffer doc = root(data, 3), pool = null;
            int depth = 0, nodes = 0, length = 0;
            for (int p = u16(doc,2); p < doc.limit();) {
                ByteBuffer c = chunk(doc,p);
                p += c.limit();
                int type = u16(c,0);
                if (type == 1) pool = c;
                if (type == 259) require(--depth >= 0);
                if (type != 258) continue;
                require(++nodes <= 5000 && depth < 128);
                String tag = string(pool,c.getInt(20));
                int first = 16+u16(c,24), step = u16(c,26), count = u16(c,28);
                require(step>=20 && count<=256 && tag.length()<=256);
                Map<String,String> attrs = new HashMap<>();
                for (int i=0; i<count; i++) {
                    int at = first+i*step;
                    String key = string(pool,c.getInt(at+4));
                    int format = c.get(at+15)&255, value = c.getInt(at+16);
                    String text = "";
                    if (format==3) text = string(pool,value);
                    else if (format==1 && key.equals("networkSecurityConfig"))
                        text = String.format(Locale.ROOT,"@0x%08x",value);
                    else if (format==1) text = (key.equals("id") ? ids : labels).get(value);
                    else if (format==16 || format==17) text = String.valueOf(value);
                    else if (format>=28 && format<=31) text = String.format(Locale.ROOT,"#%06x",value & 0xffffff);
                    if (text!=null && !text.isEmpty()) {
                        length += text.length()+key.length();
                        require(length<1000000);
                        attrs.put(key,text);
                    }
                }
                visitor.start(tag,attrs,depth++);
            }
            require(depth==0 && nodes>0);
        } catch (RuntimeException e) {
            throw new IOException("Unsupported Android binary XML.");
        }
    }

    JSONObject manifest(Archive a) throws IOException, JSONException {
        JSONObject result = new JSONObject().put("min","?").put("target","?");
        for (String key : new String[]{"activities","services","receivers","providers","permissions"})
            result.put(key,new JSONArray());
        parse(a.read("AndroidManifest.xml", 2*Archive.MB,true),(tag,attrs,depth)->{
            String name = attrs.get("name");
            if (depth==0 && tag.equals("manifest")) {
                result.put("name",attrs.get("package")).put("version",attrs.get("versionName"))
                        .put("versionCode",attrs.get("versionCode"));
            } else if (depth==1 && tag.equals("application")) {
                result.put("networkConfig",attrs.get("networkSecurityConfig"));
            } else if (tag.equals("uses-sdk")) {
                if (attrs.containsKey("minSdkVersion")) result.put("min",attrs.get("minSdkVersion"));
                if (attrs.containsKey("targetSdkVersion")) result.put("target",attrs.get("targetSdkVersion"));
            } else if (name!=null) {
                switch(tag) {
                    case "activity": case "activity-alias": result.getJSONArray("activities").put(name); break;
                    case "service": case "receiver": case "provider": result.getJSONArray(tag+"s").put(name); break;
                    case "uses-permission": case "uses-permission-sdk-23": result.getJSONArray("permissions").put(name); break;
                }
            }
        });
        if (result.optString("name").isEmpty()) throw new IOException("Missing Android package name.");
        return result;
    }

    JSONArray list() throws JSONException {
        JSONArray items = new JSONArray();
        for (Map.Entry<String,String> e : layouts.entrySet())
            items.put(new JSONArray().put(e.getKey()).put(e.getValue()));
        return items;
    }

    JSONArray find(Archive archive, String input) throws JSONException, IOException {
        String term = input.trim().toLowerCase(Locale.ROOT);
        if (term.isEmpty() || term.length() > 100) throw new IOException("Enter 1–100 characters.");
        JSONArray matches = new JSONArray();
        long remaining = 16 * Archive.MB;
        for (String path : layouts.keySet()) {
            remaining -= archive.entries.get(path).getSize();
            if (remaining < 0) throw new IOException("Layouts exceed 16 MiB. Search by name instead.");
            JSONArray rows;
            try { rows = screen(archive, path); }
            catch (IOException unsupported) { continue; }
            for (int i = 0; i < rows.length(); i++) {
                String text = rows.getJSONObject(i).optString("label");
                if (text.toLowerCase(Locale.ROOT).contains(term)) {
                    matches.put(path);
                    break;
                }
            }
        }
        return matches;
    }

    JSONArray screen(Archive a, String path) throws IOException, JSONException {
        if (!layouts.containsKey(path)) throw new IOException("Unknown layout.");
        JSONArray rows = new JSONArray();
        parse(a.read(path, Archive.MB,true),(tag,attrs,depth)->{
            String widget = tag.substring(tag.lastIndexOf('.')+1);
            if (rows.length() >= 160) throw new IOException("This layout exceeds 160 preview elements.");
            String label = "";
            for (String key : new String[]{"text","hint","contentDescription","title","id"}) {
                if (attrs.containsKey(key)) { label=attrs.get(key); break; }
            }
            if (label.isEmpty() && (widget.endsWith("Layout") || widget.endsWith("Group") ||
                    widget.equals("merge") || widget.equals("ScrollView") || widget.equals("Space"))) return;
            String kind = widget.contains("Switch") || widget.contains("CheckBox") ? "switch"
                    : widget.contains("Image") ? "image" : widget.contains("Button") ? "button"
                    : widget.contains("EditText") ? "input" : "text";
            rows.put(new JSONObject().put("kind",kind).put("widget",widget)
                    .put("label",label.isEmpty()?widget:label.substring(0,Math.min(512,label.length())))
                    .put("color",attrs.get("textColor")));
        });
        return rows;
    }
}

package com.blacklabs.appmechanic;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Portable project schema. No executable content, class names, URLs or permissions. */
public final class Blueprint {
    public static final int MAX = 196608;
    private static final Set<String> TYPES = new HashSet<>(Arrays.asList(
        "heading","text","button","field","switch","check","slider","progress","card","divider","space"));
    static void require(boolean ok, String error) throws IOException {
        if (!ok) throw new IOException(error);
    }
    private static String text(JSONObject data,String key,int limit) throws Exception {
        Object v=data.opt(key);
        require(v instanceof String && ((String)v).length()<=limit,"Invalid "+key);
        return (String)v;
    }
    private static void keys(JSONObject object,String... names) throws Exception {
        List<String> accepted=Arrays.asList(names);
        Iterator<String> keys=object.keys();
        while(keys.hasNext()) require(accepted.contains(keys.next()),"Unknown project property");
    }
    private static void range(JSONObject data,String key,int min,int max) throws IOException {
        Object n=data.opt(key);
        if(n!=null) require(n instanceof Integer && (Integer)n>=min && (Integer)n<=max,"Invalid "+key);
    }
    public static JSONObject read(String raw) throws Exception {
        require(raw!=null && raw.length()<=MAX && raw.getBytes("UTF-8").length<=MAX,"Project exceeds 192 KiB");
        JSONObject p=new JSONObject(raw);
        keys(p,"format","id","name","accent","background","pages");
        require("studio.flow/1".equals(p.optString("format")),"Expected a Studio visual project");
        require(text(p,"id",48).matches("[a-z][a-z0-9_]{2,47}"),"Use a lowercase project ID");
        String name=text(p,"name",48);
        require(!name.trim().isEmpty() && name.equals(name.trim()) && !name.matches("(?s).*\\p{C}.*"),"Check the application name");
        for(String key:new String[]{"accent","background"})
            require(text(p,key,7).matches("#[a-fA-F0-9]{6}"),"Use a six-digit RGB color");
        JSONArray pages=p.getJSONArray("pages");
        require(pages.length()>=1 && pages.length()<=24,"Keep 1–24 screens");
        for(int i=0;i<pages.length();i++){
            JSONObject page=pages.getJSONObject(i);
            keys(page,"title","items");
            require(!text(page,"title",64).trim().isEmpty(),"Enter a screen name");
            JSONArray items=page.getJSONArray("items");
            require(items.length()<=64,"Use at most 64 elements per screen");
            for(int j=0;j<items.length();j++){
                JSONObject item=items.getJSONObject(j);
                keys(item,"type","text","color","size","radius","padding","align","width","action","target","message","value");
                String type=text(item,"type",24);
                require(TYPES.contains(type),"Unsupported control");
                text(item,"text",512);
                range(item,"size",10,48);
                range(item,"padding",0,48);
                range(item,"radius",0,48);
                range(item,"width",30,100);
                range(item,"value",0,100);
                if(item.has("color")) require(text(item,"color",7).matches("#[a-fA-F0-9]{6}"),"Invalid element color");
                if(item.has("align")) require(text(item,"align",10).matches("start|center|end"),"Invalid alignment");
                if(type.equals("button")){
                    String action=text(item,"action",12);
                    require(action.matches("open|back|dialog|count"),"Choose a button action");
                    if(action.equals("open")){
                        require(item.has("target"),"Choose a target screen");
                        range(item,"target",0,pages.length()-1);
                    }
                    if(action.equals("dialog")) require(!text(item,"message",512).trim().isEmpty(),"Enter a dialog message");
                }
            }
        }
        return p;
    }
}

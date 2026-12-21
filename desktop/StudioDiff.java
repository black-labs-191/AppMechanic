package com.blacklabs.appmechanic;

import java.util.*;
import org.json.*;

/** Structural, human-readable comparison of two validated Studio documents. */
final class StudioDiff {
    private StudioDiff(){}
    static String compare(String before,String after) throws Exception {
        JSONObject left=Blueprint.read(before),right=Blueprint.read(after);
        StringBuilder out=new StringBuilder("Studio project revision comparison\n\n");
        for(String key:new String[]{"name","accent","background","id"}){
            if(!Objects.equals(left.opt(key),right.opt(key)))
                out.append(key).append(": ").append(left.opt(key)).append(" → ").append(right.opt(key)).append("\n");
        }
        JSONArray a=left.getJSONArray("pages"),b=right.getJSONArray("pages");
        out.append("Screens: ").append(a.length()).append(" → ").append(b.length()).append("\n");
        int changes=0;
        for(int p=0;p<Math.max(a.length(),b.length());p++){
            if(p>=a.length()){out.append("+ Screen ").append(p+1).append(": ").append(b.getJSONObject(p).getString("title")).append("\n");changes++;continue;}
            if(p>=b.length()){out.append("- Screen ").append(p+1).append(": ").append(a.getJSONObject(p).getString("title")).append("\n");changes++;continue;}
            JSONObject old=a.getJSONObject(p),now=b.getJSONObject(p);
            if(!old.getString("title").equals(now.getString("title"))){
                out.append("Screen ").append(p+1).append(" title: ").append(old.getString("title")).append(" → ").append(now.getString("title")).append("\n");changes++;
            }
            JSONArray oldItems=old.getJSONArray("items"),newItems=now.getJSONArray("items");
            for(int i=0;i<Math.max(oldItems.length(),newItems.length());i++){
                String prefix="Screen "+(p+1)+", control "+(i+1)+": ";
                if(i>=oldItems.length()){out.append("+ ").append(prefix).append(newItems.getJSONObject(i)).append("\n");changes++;continue;}
                if(i>=newItems.length()){out.append("- ").append(prefix).append(oldItems.getJSONObject(i)).append("\n");changes++;continue;}
                JSONObject x=oldItems.getJSONObject(i),y=newItems.getJSONObject(i);
                Set<String> keys=new TreeSet<>();keys.addAll(x.keySet());keys.addAll(y.keySet());
                for(String key:keys)if(!Objects.equals(x.opt(key),y.opt(key))){
                    out.append("~ ").append(prefix).append(key).append(": ")
                        .append(x.has(key)?x.opt(key):"(absent)").append(" → ")
                        .append(y.has(key)?y.opt(key):"(absent)").append("\n");changes++;
                }
            }
        }
        if(changes==0&&left.similar(right))out.append("No structural changes.\n");
        return out.toString();
    }
}

package com.blacklabs.studiotest;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.webkit.WebView;
import java.util.concurrent.*;

/** Separate test APK, signed only with the matching CI debug key. Runs on a clean emulator. */
public final class Smoke extends Instrumentation {
    private WebView web;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private WebView find(View v) {
        if (v instanceof WebView) return (WebView)v;
        if (v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {
                WebView found=find(g.getChildAt(i));
                if (found!=null) return found;
            }
        }
        return null;
    }

    private String eval(String expr) throws Exception {
        ArrayBlockingQueue<String> result=new ArrayBlockingQueue<>(1);
        runOnMainSync(() -> web.evaluateJavascript(expr,answer -> result.offer(String.valueOf(answer))));
        return result.poll(8,TimeUnit.SECONDS);
    }

    @Override public void onStart() {
        Bundle status=new Bundle();
        try {
            Intent i=new Intent(Intent.ACTION_MAIN).setClassName("com.blacklabs.appmechanic",
                    "com.blacklabs.appmechanic.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Activity activity=startActivitySync(i);
            runOnMainSync(() -> web=find(activity.getWindow().getDecorView()));
            if(web==null) throw new Exception("WebView missing");
            for(int n=0;n<100 && !"true".equals(eval("typeof request==='function'"));n++) Thread.sleep(200);
            eval("window.proof='running'; (async()=>{try{"+
                "const name='com.blacklabs.studiocard', all=await request('appList');"+
                "if(!all.some(r=>r.name===name))throw Error('discovery');"+
                "const icons=await request('appIcons',{names:[name]});"+
                "if(!icons[name]?.startsWith('data:image/png'))throw Error('icon');"+
                "const info=await request('appInfo',{name});"+
                "if(!info.certificates.length||!info.components.length||!info.inventory.dex)throw Error('metadata');"+
                "await openProject('appOpen',{name,updated:info.updated,versionCode:info.versionCode});overview();"+
                "if(project.name!==name||!project.layouts.length)throw Error('package');"+
                "const data=await request('layout',{path:project.layouts[0][0]});"+
                "if(!data.length)throw Error('layout');"+
                "const copy=await request('projectSave',{title:'Studio test',tags:'emulator',drafts:[]});"+
                "await request('close');await openProject('projectOpen',{key:copy.key});"+
                "if(project.title!=='Studio test'||project.name!==name)throw Error('restore');"+
                "window.proof='PASS '+all.length+' visible packages, icon, certificate, components, DEX, installed APK import, layout, project save and restore';"+
                "}catch(e){window.proof='ERROR '+e.message}})();void 0");
            for(int n=0;n<160;n++) {
                String proof=eval("window.proof");
                if(proof!=null && proof.startsWith("\"PASS")) {
                    status.putString("proof",proof);
                    finish(Activity.RESULT_OK,status);
                    return;
                }
                if(proof!=null && proof.startsWith("\"ERROR")) throw new Exception(proof);
                Thread.sleep(250);
            }
            throw new Exception("Timed out. Check WebView version and startup.");
        } catch(Exception e) {
            status.putString("failure",e.toString());
            finish(Activity.RESULT_CANCELED,status);
        }
    }
}

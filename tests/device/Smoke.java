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

    private void testVisualBuild(Bundle status) throws Exception {
        String data;
        try(java.io.InputStream in=getContext().getAssets().open("flow.json")){
            data=new String(in.readAllBytes(),"UTF-8");
        }
        String raw=org.json.JSONObject.quote(data);
        eval("window.flowResult='waiting';(async()=>{try{let value="+raw+";"+
            "const row=await request('flowBuild',{value});"+
            "const copy=await request('flowOpen',{key:row.key});"+
            "if(copy!==value||row.artifact.package!=='studio.local.fieldnotes')throw Error('restore or package');"+
            "window.flowResult=row.key;}catch(e){window.flowResult='error '+e.message}})();void 0");
        String result="";
        for(int i=0;i<100;i++){
            Thread.sleep(300);
            result=eval("window.flowResult");
            if(!"\"waiting\"".equals(result))break;
        }
        if(result==null||!result.matches("\"[0-9a-f-]{36}\""))throw new Exception("Visual build "+result);
        String key=result.substring(1,37);
        java.io.File apk=new java.io.File(getTargetContext().getNoBackupFilesDir(),"flows/"+key+"/app.apk");
        android.content.ContentValues file=new android.content.ContentValues();
        file.put("_display_name","FieldNotesDevice.apk");
        file.put("mime_type","application/vnd.android.package-archive");
        android.content.ContentResolver r=getTargetContext().getContentResolver();
        android.net.Uri uri=r.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,file);
        try(java.io.OutputStream out=r.openOutputStream(uri)){
            java.nio.file.Files.copy(apk.toPath(),out);
        }
        status.putString("builder","PASS Keystore APK and checkpoint "+apk.length());
        ActivityMonitor monitor=addMonitor("com.blacklabs.appmechanic.FlowActivity",null,false);
        eval("request('flowPreview',{value:"+raw+",page:0});void 0");
        Activity activity=waitForMonitorWithTimeout(monitor,8000);
        removeMonitor(monitor);
        if(activity==null)throw new Exception("Native project preview missing");
        waitForIdleSync();
        boolean[] hit={false};
        runOnMainSync(()->{
            ViewGroup content=activity.findViewById(android.R.id.content);
            ViewGroup scroller=(ViewGroup)content.getChildAt(0);
            ViewGroup page=(ViewGroup)scroller.getChildAt(0);
            hit[0]=((android.widget.TextView)page.getChildAt(1)).getText().toString().equals("My observations");
            page.getChildAt(1).performLongClick();
        });
        waitForIdleSync();
        if(!hit[0])throw new Exception("Rendered control mismatch");
        status.putString("visual","PASS preview and long press");
    }

    private void testPicker() throws Exception {
        // Request a deterministic starting directory on a new emulator. Selection and grant
        // still come from the system's real DocumentsUI and the app's normal picker callback.
        ActivityMonitor chooser=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent intent) {
                if(Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction()))
                    intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                        android.provider.DocumentsContract.buildDocumentUri(
                            "com.android.externalstorage.documents","primary:Download"));
                return null;
            }
        };
        addMonitor(chooser);
        // A separate ADB driver operates DocumentsUI like an external user. This process
        // only checks the result from the actual activity callback and project decoder.
        eval("window.pickerResult='waiting'; openProject('import').then(()=>{window.pickerResult=project.name},e=>{window.pickerResult='error '+e.message});void 0");
        String result="";
        for(int n=0;n<78;n++) {
            Thread.sleep(700);
            result=eval("window.pickerResult");
            if("\"com.blacklabs.studiocard\"".equals(result))return;
            if(result!=null && result.contains("error "))throw new Exception("Picker "+result);
        }
        throw new Exception("Picker result "+result);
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
                "const check=(await request('audit')).original;"+
                "if(check.name!==name||check.sha256.length!==64||check.signature!=='Verified'||!check.files)throw Error('audit '+check.signature);"+
                "const system=await request('deviceInfo');"+
                "if(system.api!==34||!system.ram||!system.storage||system.enabled)throw Error('device readings');"+
                "await request('alertEnable');await request('alertTest');await request('alertDisable');"+
                "const copy=await request('projectSave',{title:'Studio test',tags:'emulator',drafts:[]});"+
                "await request('close');await openProject('projectOpen',{key:copy.key});"+
                "if(project.title!=='Studio test'||project.name!==name)throw Error('restore');"+
                "window.proof='PASS audit, device, notifications, '+all.length+' visible packages, icon, certificate, components, DEX, installed APK import, layout, project save and restore';"+
                "}catch(e){window.proof='ERROR '+e.message}})();void 0");
            for(int n=0;n<160;n++) {
                String proof=eval("window.proof");
                if(proof!=null && proof.startsWith("\"PASS")) {
                    status.putString("proof",proof);
                    ActivityMonitor monitor=addMonitor("com.blacklabs.appmechanic.CardPreview",null,false);
                    eval("request('cardPreview',{greeting:'Edited card',accent:'#5046AB'});void 0");
                    Activity preview=waitForMonitorWithTimeout(monitor,10000);
                    removeMonitor(monitor);
                    if(preview==null)throw new Exception("No native preview");
                    waitForIdleSync();
                    boolean[] rendered={false};
                    runOnMainSync(() -> {
                        ViewGroup content=preview.findViewById(android.R.id.content);
                        ViewGroup card=(ViewGroup)content.getChildAt(0);
                        android.widget.Button b=(android.widget.Button)card.getChildAt(2);
                        b.performClick();
                        rendered[0]=b.getText().toString().equals("Taps 1") &&
                            ((android.widget.TextView)card.getChildAt(1)).getText().toString().equals("Edited card");
                        preview.finish();
                    });
                    if(!rendered[0])throw new Exception("Native preview value mismatch");
                    status.putString("native","PASS source layout, edited text and button");
                    waitForIdleSync();
                    testPicker();
                    status.putString("picker","PASS Android document picker and base import");
                    testVisualBuild(status);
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

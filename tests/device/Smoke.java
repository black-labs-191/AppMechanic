package com.blacklabs.studiotest;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.webkit.WebView;
import android.view.accessibility.AccessibilityNodeInfo;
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

    private String found="";
    private boolean seek(AccessibilityNodeInfo node,String target) {
        if(node==null)return false;
        String value=String.valueOf(node.getText())+" "+String.valueOf(node.getContentDescription());
        if(found.length()<350&&!value.equals("null null"))found+=" "+value.replace("null","");
        // The leading thumbnail has an accessibility description of "Preview the file …".
        // Only tap the filename text to select a document and receive the URI grant.
        boolean match=target.equals("StudioCard") ?
            String.valueOf(node.getText()).startsWith("StudioCard") : value.contains(target);
        if(match && node.isVisibleToUser()){
            android.graphics.Rect bounds=new android.graphics.Rect();
            node.getBoundsInScreen(bounds);
            if(!bounds.isEmpty()){
                long down=android.os.SystemClock.uptimeMillis();
                for(int action:new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}){
                    MotionEvent e=MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),
                        action,bounds.centerX(),bounds.centerY(),0);
                    e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    getUiAutomation().injectInputEvent(e,true);
                    e.recycle();
                }
                return true;
            }
        }
        for(int i=0;i<node.getChildCount();i++) if(seek(node.getChild(i),target))return true;
        return false;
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
        UiAutomation ui=getUiAutomation();
        eval("window.pickerResult='waiting'; openProject('import').then(()=>{window.pickerResult=project.name},e=>{window.pickerResult='error '+e.message});void 0");
        String result="";
        for(int n=0;n<25;n++) {
            Thread.sleep(700);
            result=eval("window.pickerResult");
            if("\"com.blacklabs.studiocard\"".equals(result))return;
            if(result!=null && result.contains("error "))throw new Exception("Picker "+result);
            AccessibilityNodeInfo root=ui.getRootInActiveWindow();
            if(root==null)continue;
            found=""+root.getPackageName();
            if(!found.contains("documentsui"))continue;
            if(seek(root,"StudioCard"))continue;
            if(n==6||n==14)seek(root,"Show roots");
            if(n==8||n==16)seek(root,"Downloads");
        }
        throw new Exception("Picker "+result+" "+found);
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

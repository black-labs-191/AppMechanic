package com.blacklabs.appmechanic;

import android.app.*;
import android.content.Intent;
import android.content.pm.*;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipEntry;
import org.json.*;

public final class Main extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView web;
    private InstalledApps installed;
    private Archive archive;
    private VisualIndex visuals;
    private File temporary;
    private JSONObject picker, pendingAlert;
    // Picker grants and these five document handles live only in this activity.
    private final LinkedHashMap<String,Uri> recents = new LinkedHashMap<>();
    private void stage(JSONObject req, String text) {
        runOnUiThread(() -> {
            if (!isDestroyed()) web.evaluateJavascript("workspace.progress(" + req.optInt("id") + "," + JSONObject.quote(text) + ")", null);
        });
    }
    private static final String HOME = "file:///android_asset/index.html";

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        installed = new InstalledApps(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        web = new WebView(this);
        FrameLayout container = new FrameLayout(this);
        container.addView(web);
        if (Build.VERSION.SDK_INT >= 35) {
            container.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(container);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Mechanic");
        web.loadUrl(HOME);
        worker.execute(() -> {
            File[] stale = getCacheDir().listFiles((d, n) -> n.startsWith("import-") && n.endsWith(".apk"));
            if (stale != null) for (File f : stale) f.delete();
            // Same single worker as save, import and delete, so cleanup never overlaps them.
            try {
                JSONObject cleaned = vault().cleanup();
                if (cleaned.getJSONArray("failed").length() > 0)
                    android.util.Log.w("AppMechanic", "Project cleanup incomplete: " + cleaned.getJSONArray("failed"));
            } catch (Exception error) {
                android.util.Log.w("AppMechanic", "Project cleanup failed", error);
            }
        });
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.goBack && goBack()", result -> {
            if (!"true".equals(result)) super.onBackPressed();
        });
    }

    @Override public void onDestroy() {
        web.removeJavascriptInterface("Mechanic");
        web.destroy();
        worker.execute(()->{clearProject();if(splitFile!=null)splitFile.delete();});
        worker.shutdown();
        super.onDestroy();
    }

    private File activeSource, splitFile;
    private JSONObject audit;
    private ProjectVault vault() {
        return new ProjectVault(new File(getNoBackupFilesDir(), "projects"));
    }

    private void clearProject() {
        audit=null;
        activeSource = null;
        if (archive != null) try { archive.close(); } catch (IOException ignored) {}
        if (temporary != null) temporary.delete();
        archive = null;
        visuals = null;
        temporary = null;
    }

    private void reply(JSONObject request, Object value, String error) {
        JSONArray packet = new JSONArray().put(request.optInt("id")).put(value).put(error);
        String encoded = Base64.encodeToString(packet.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        runOnUiThread(() -> {
            if (!isDestroyed()) web.evaluateJavascript("receive('" + encoded + "')", null);
        });
    }

    private void failure(JSONObject req, Exception e) {
        String message = e instanceof IOException ? e.getMessage() : null;
        if (message == null || message.length() > 200) message = "Could not complete the operation. Check the file and try again.";
        reply(req, null, message);
    }

    @SuppressWarnings("deprecation")
    public final class Bridge {
        @JavascriptInterface public String systemColors() {
            if (Build.VERSION.SDK_INT < 31) return "";
            return String.format(Locale.ROOT, "#%06x,#%06x,#%06x",
                    getColor(android.R.color.system_accent1_700) & 0xffffff,
                    getColor(android.R.color.system_accent1_100) & 0xffffff,
                    getColor(android.R.color.system_accent1_200) & 0xffffff);
        }
        @JavascriptInterface public void feedback() {
            runOnUiThread(() -> web.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY));
        }
        @JavascriptInterface public String resources() {
            Runtime r = Runtime.getRuntime();
            return getFilesDir().getUsableSpace() + "," + (r.totalMemory()-r.freeMemory()) + "," + r.maxMemory();
        }
        @JavascriptInterface public String appearance() {
            return getPreferences(MODE_PRIVATE).getString("appearance", "{}");
        }
        @JavascriptInterface public void saveAppearance(String json) {
            if (json.length() <= 1024) getPreferences(MODE_PRIVATE).edit().putString("appearance",json).apply();
        }
        @JavascriptInterface public void bars(String mode) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                boolean light = "Light".equals(mode);
                int bg = light ? 0xfff6f8fb : "Dark".equals(mode) ? 0xff14191f : 0xff000000;
                Window w = getWindow();
                w.getDecorView().setBackgroundColor(bg);
                if (Build.VERSION.SDK_INT >= 30 && w.getInsetsController() != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    w.getInsetsController().setSystemBarsAppearance(light ? mask : 0, mask);
                } else {
                    w.getDecorView().setSystemUiVisibility(light ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
                }
                if (Build.VERSION.SDK_INT < 35) {
                    w.setStatusBarColor(bg);
                    w.setNavigationBarColor(bg);
                }
            });
        }
        @JavascriptInterface public void send(String input) {
            try {
                JSONObject req = new JSONObject(input);
                String op = req.getString("op");
                if (exports.contains(op) || op.equals("import") || op.equals("auditCompare") || op.equals("setImport") || op.equals("flowImport") || op.equals("recipeImport") || op.equals("sourceCatalog") || op.equals("replace") || op.equals("projectRestore"))
                    runOnUiThread(() -> choose(req));
                else if(op.equals("alertEnable")||op.equals("alertTest"))runOnUiThread(()->{
                    if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
                        pendingAlert=req; requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},92);
                    }else worker.execute(()->process(req,null));
                });
                else if (op.equals("ai")) runOnUiThread(() -> ask(req));
                else worker.execute(() -> process(req, null));
            } catch (JSONException ignored) {}
        }
    }

    private static final List<String> exports = Arrays.asList("extract","export","layoutExport",
            "appBase","appSet","appReport","cardPlan","resourcePlan","flowApk","flowJson","auditExport","desktopExport","recipeExport","projectBackup");

    private void choose(JSONObject req) {
        String op=req.optString("op");
        boolean save = exports.contains(op);
        Intent intent = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(req.optString("op").equals("replace") ? "image/*" : "*/*");
        if (op.equals("projectRestore")) intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/zip","application/x-zip-compressed","application/octet-stream"});
        if (save) {
            if(op.equals("desktopExport")){
                intent.setType("application/java-archive");intent.putExtra(Intent.EXTRA_TITLE,"AppMechanic-PC.jar");
            }else if(op.equals("recipeExport")){
                intent.setType("application/json");intent.putExtra(Intent.EXTRA_TITLE,"workflow.json");
            }else if (op.equals("flowApk") || op.equals("flowJson") || op.equals("auditExport")) {
                boolean apk=op.equals("flowApk");
                intent.setType(apk?"application/vnd.android.package-archive":"application/json");
                intent.putExtra(Intent.EXTRA_TITLE,op.equals("auditExport")?"inspection.json":
                    req.optString("name","studio").replaceAll("[^A-Za-z0-9_-]","_")+(apk?".apk":".json"));
            } else if (op.equals("cardPlan") || op.equals("resourcePlan")) {
                intent.setType("application/json");
                intent.putExtra(Intent.EXTRA_TITLE,op.equals("cardPlan")?"studio-card.json":"build-plan.json");
            } else if (op.startsWith("app")) {
                boolean report=op.equals("appReport"), set=op.equals("appSet");
                intent.setType(report?"application/json":set?"application/zip":"application/vnd.android.package-archive");
                String name=req.optString("name").replaceAll("[^A-Za-z0-9_.]","_");
                intent.putExtra(Intent.EXTRA_TITLE,name+(report?"-report.json":set?"-apks.zip":"-base.apk"));
            } else if (op.equals("layoutExport")) {
                intent.setType("application/xml");
                intent.putExtra(Intent.EXTRA_TITLE, "studio_preview.xml");
            } else if (req.optString("op").equals("export")) {
                intent.setType("application/zip");
                intent.putExtra(Intent.EXTRA_TITLE, req.optBoolean("only") ? "changes.zip" : "assets.zip");
            } else if (op.equals("projectBackup")) {
                intent.setType("application/zip");
                intent.putExtra(Intent.EXTRA_TITLE, req.optString("name","project").replaceAll("[^A-Za-z0-9_-]","_") + ".apkbackup.zip");
            } else {
                intent.setType("application/octet-stream");
                intent.putExtra(Intent.EXTRA_TITLE, new File(req.optString("path")).getName());
            }
        }
        picker = req;
        try { startActivityForResult(intent, 90); }
        catch (Exception e) { picker = null; failure(req, e); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if(code==91){
            if(result==RESULT_OK && data!=null)web.evaluateJavascript("flowStudio.locate("+
                data.getIntExtra("page",0)+","+data.getIntExtra("item",0)+")",null);
            return;
        }
        if (code != 90 || picker == null) return;
        JSONObject req = picker;
        picker = null;
        Uri uri = data == null ? null : data.getData();
        if (result != RESULT_OK || uri == null) reply(req, null, "cancel");
        else if (!"content".equals(uri.getScheme())) reply(req, null, "Select a document from Files.");
        else worker.execute(() -> process(req, uri));
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code!=92||pendingAlert==null)return;
        JSONObject req=pendingAlert; pendingAlert=null;
        if(results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED)reply(req,null,"Notification permission denied. Building still works.");
        else worker.execute(()->process(req,null));
    }

    private static JSONArray componentNames(ComponentInfo[] components) {
        JSONArray result = new JSONArray();
        if (components != null) for (ComponentInfo c : components) result.put(c.name);
        return result;
    }

    private JSONObject load(Uri uri, JSONObject req) throws Exception {
        String key = "projectOpen".equals(req.optString("op")) ? req.getString("key") : null;
        boolean fromDevice = "appOpen".equals(req.optString("op"));
        boolean part="setOpen".equals(req.optString("op"));
        boolean cache = part || fromDevice || uri!=null;
        File apk = key != null ? vault().source(key) : !cache ? new File(getApplicationInfo().sourceDir)
                : File.createTempFile("import-", ".apk", getCacheDir());
        Archive candidate = null;
        try {
            if(part){
                if(splitFile==null||!splitFile.exists())throw new IOException("Select a split package first.");
                stage(req,"Reading selected APK…");
                try(Archive parts=new Archive(splitFile,true);OutputStream out=new FileOutputStream(apk)){
                    parts.write(req.getString("part"),out,Archive.MAX,true);
                }
            }else if (fromDevice) {
                PackageInfo selected=installed.resolve(req,false);
                stage(req,"Copying installed base APK…");
                try (OutputStream out=new FileOutputStream(apk)) {
                    InstalledApps.files(selected).copyBase(out,n -> stage(req,"Copied "+n/Archive.MB+" MiB…"));
                }
                installed.resolve(req,false);
            } else if (uri != null) {
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(apk)) {
                    stage(req,"Copying to private storage…");
                    Archive.copy(in, out, Archive.MAX, bytes ->
                            stage(req, "Copied " + (bytes/Archive.MB) + " MiB…"));
                }
            }
            stage(req,"Indexing archive…");
            candidate = new Archive(apk);
            stage(req,"Reading resources and manifest…");
            VisualIndex index = new VisualIndex(candidate);
            PackageInfo pkg = candidate.wrapped ? null : getPackageManager().getPackageArchiveInfo(apk.getPath(), PackageManager.GET_PERMISSIONS
                    | PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                    | PackageManager.GET_PROVIDERS | PackageManager.GET_RECEIVERS);
            JSONArray files = new JSONArray();
            for (String name : candidate.entries.keySet()) {
                ZipEntry e = candidate.entries.get(name);
                files.put(new JSONArray().put(name).put(e.getSize()).put(Archive.kind(name)).put(Archive.editable(name)));
            }
            JSONObject info = pkg == null ? index.manifest(candidate) : new JSONObject().put("name", pkg.packageName).put("version", pkg.versionName)
                    .put("versionCode",InstalledApps.code(pkg)).put("min", pkg.applicationInfo.minSdkVersion).put("target", pkg.applicationInfo.targetSdkVersion)
                    .put("activities", componentNames(pkg.activities)).put("services", componentNames(pkg.services))
                    .put("receivers", componentNames(pkg.receivers)).put("providers", componentNames(pkg.providers))
                    .put("permissions", pkg.requestedPermissions == null ? new JSONArray() :
                            new JSONArray(Arrays.asList(pkg.requestedPermissions)));
            if (fromDevice && !req.getString("name").equals(info.optString("name")))
                throw new IOException("Base package identity changed. Refresh the app list.");
            info.put("sample", !cache).put("size", apk.length()).put("files", files)
                    .put("layouts", index.list()).put("wrapped",candidate.wrapped);
            if (uri != null) {
                String id = null;
                for (Map.Entry<String,Uri> entry : recents.entrySet())
                    if (entry.getValue().equals(uri)) id = entry.getKey();
                if (id==null) id=UUID.randomUUID().toString();
                recents.remove(id);
                recents.put(id,uri);
                if (recents.size()>5) recents.remove(recents.keySet().iterator().next());
                info.put("recentId",id);
            }
            if (key != null) vault().restore(key,candidate,info);
            clearProject();
            activeSource = apk;
            visuals = index;
            archive = candidate;
            temporary = cache ? apk : null;
            return info;
        } catch (Exception e) {
            if (candidate != null) candidate.close();
            if (cache) apk.delete();
            throw e;
        }
    }

    private static String mime(byte[] bytes) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        if (opts.outWidth < 1 || opts.outHeight < 1 || (long) opts.outWidth * opts.outHeight > 12000000
                || !Arrays.asList("image/jpeg", "image/png", "image/webp").contains(opts.outMimeType))
            throw new IOException("Choose a valid PNG, JPEG or WebP up to 12 megapixels.");
        return opts.outMimeType;
    }

    private void process(JSONObject req, Uri uri) {
        String op = req.optString("op"), path = req.optString("path");
        try {
            Object result = true;
            switch (op) {
                case "desktopExport":{
                    try(InputStream in=getAssets().open("AppMechanic-PC.jar");
                        OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        Archive.copy(in,out,4*Archive.MB);
                    }
                    break;
                }
                case "setImport":{
                    File candidate=File.createTempFile("import-",".apk",getCacheDir());
                    try{
                        stage(req,"Reading split package…");
                        try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(candidate)){
                            Archive.copy(in,out,Archive.MAX);
                        }
                        JSONArray parts=new JSONArray();
                        try(Archive set=new Archive(candidate,true)){
                            for(Map.Entry<String,ZipEntry> entry:set.entries.entrySet())
                                parts.put(new JSONObject().put("path",entry.getKey()).put("bytes",entry.getValue().getSize()));
                        }
                        if(splitFile!=null)splitFile.delete();
                        splitFile=candidate;
                        result=parts;
                    }finally{if(splitFile!=candidate)candidate.delete();}
                    break;
                }
                case "setOpen":result=load(null,req);break;
                case "deviceInfo":result=new DeviceDesk(this).info();break;
                case "alertEnable":case "alertDisable":
                    new DeviceDesk(this).configure(op.equals("alertEnable"));break;
                case "alertTest":
                    new DeviceDesk(this).notify("AppMechanic test","Build notifications are available.",true);break;
                case "alertSettings":
                    new DeviceDesk(this).settings();break;
                case "audit":case "auditCompare":{
                    if(activeSource==null)throw new IOException("Open a package first.");
                    stage(req,"Checking archive contents and signature…");
                    PackageAudit original=new PackageAudit(getPackageManager(),activeSource);
                    JSONObject data;
                    if(op.equals("auditCompare")){
                        File other=File.createTempFile("import-",".apk",getCacheDir());
                        try{
                            try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(other)){
                                Archive.copy(in,out,Archive.MAX);
                            }
                            stage(req,"Comparing the selected package…");
                            data=original.compare(new PackageAudit(getPackageManager(),other));
                        }finally{other.delete();}
                    }else data=new JSONObject().put("original",original.report);
                    if(data.toString().getBytes(StandardCharsets.UTF_8).length>2*Archive.MB)
                        throw new IOException("This comparison exceeds the 2 MiB report limit.");
                    audit=data;result=data;
                    break;
                }
                case "auditExport":{
                    if(audit==null)throw new IOException("Run a scan first.");
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        out.write(audit.toString(2).getBytes(StandardCharsets.UTF_8));
                    }
                    break;
                }
                case "flowPreview":{
                    String raw=req.getString("value");
                    JSONObject blueprint=Blueprint.read(raw);
                    int page=req.optInt("page",0);
                    if(page<0||page>=blueprint.getJSONArray("pages").length())throw new IOException("Unknown screen");
                    Intent preview=new Intent(this,FlowActivity.class).putExtra("project",raw).putExtra("page",page);
                    runOnUiThread(()->startActivityForResult(preview,91));
                    break;
                }
                case "flowSave": case "flowBuild":
                    result=new FlowStore(this).save(req.getString("value"),op.equals("flowBuild"),msg->stage(req,msg));
                    if(op.equals("flowBuild")){
                        try{new DeviceDesk(this).notify("APK verified","Open AppMechanic → App builder → Versions to export.",false);}
                        catch(Exception blocked){((JSONObject)result).put("alertBlocked",true);}
                    }
                    break;
                case "flowList":result=new FlowStore(this).list();break;
                case "flowOpen":result=new FlowStore(this).open(req.getString("key"));break;
                case "flowApk":{
                    File file=new FlowStore(this).checked(req.getString("key"),true);
                    try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        Archive.copy(in,out,Archive.MB*8);
                    }
                    break;
                }
                case "recipeList":case "recipeSave":{
                    android.content.SharedPreferences prefs=getSharedPreferences("workflows",MODE_PRIVATE);
                    JSONArray rows=new JSONArray(prefs.getString("library","[]"));
                    if(op.equals("recipeList")){result=rows;break;}
                    String flow=req.getString("value");
                    JSONObject data=new JSONObject(flow);
                    if(flow.getBytes(StandardCharsets.UTF_8).length>65536||!"studio.steps/1".equals(data.optString("format"))
                        ||data.getJSONArray("steps").length()>32||rows.length()>=100||prefs.getString("library","[]").length()>512000)
                        throw new IOException("Check workflow format or export a file instead. Library limit reached.");
                    rows.put(data);
                    if(!prefs.edit().putString("library",rows.toString()).commit())throw new IOException("Cannot persist workflow.");
                    break;
                }
                case "recipeImport":case "flowImport":{
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                        Archive.copy(in,bytes,op.equals("flowImport")?Blueprint.MAX:65536);
                        String raw=bytes.toString("UTF-8");
                        if(op.equals("flowImport"))Blueprint.read(raw);
                        result=raw;
                    }
                    break;
                }
                case "cardPreview":
                    String greeting=req.getString("greeting"), accent=req.getString("accent");
                    if(greeting.trim().isEmpty() || greeting.length()>128 || !accent.matches("#[0-9a-fA-F]{6}"))
                        throw new IOException("Invalid Studio Card values.");
                    Intent preview=new Intent(this,CardPreview.class).putExtra("greeting",greeting)
                            .putExtra("accent",android.graphics.Color.parseColor(accent));
                    runOnUiThread(() -> {
                        try { startActivity(preview); reply(req,true,null); }
                        catch (RuntimeException e) { failure(req,new IOException("Unable to launch preview.")); }
                    });
                    return;
                case "dexRead":
                    if (!path.matches("classes[0-9]*[.]dex")) throw new IOException("Select a DEX file.");
                    result=Base64.encodeToString(archive.read(path,6*Archive.MB,true), Base64.NO_WRAP);
                    break;
                case "appList": result=installed.list(); break;
                case "appIcons": result=installed.icons(req.getJSONArray("names")); break;
                case "appInfo":
                    stage(req,"Reading manifest and package files…");
                    result=installed.details(installed.resolve(req,true));
                    break;
                case "appOpen": result=load(null,req); break;
                case "appLaunch": case "appSettings":
                    Intent intent=installed.intent(installed.resolve(req,false),op.equals("appSettings"));
                    runOnUiThread(() -> {
                        try { startActivity(intent); reply(req,true,null); }
                        catch (RuntimeException e) { failure(req,new IOException("Android could not open this activity.")); }
                    });
                    return;
                case "appBase": case "appSet": case "appReport":
                    boolean report=op.equals("appReport");
                    PackageInfo selected=installed.resolve(req,report);
                    PackageFiles parts=InstalledApps.files(selected);
                    try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                        if (out==null) throw new IOException("Destination unavailable.");
                        if (report) {
                            out.write(installed.details(selected).toString(2).getBytes(StandardCharsets.UTF_8));
                        } else if (op.equals("appBase")) {
                            parts.copyBase(out,n -> stage(req,"Copied "+n/Archive.MB+" MiB…"));
                        } else {
                            parts.exportSet(out,selected.packageName,InstalledApps.code(selected),
                                    n -> stage(req,"Packed "+n/Archive.MB+" MiB…"));
                        }
                    }
                    break;
                case "projectOpen": result = load(null,req); break;
                case "projectList": result = vault().list(); break;
                case "projectEdit": result = vault().edit(req); break;
                case "projectSave": result = vault().save(activeSource,archive,req); break;
                case "projectDelete": result = ProjectArchive.delete(new File(getNoBackupFilesDir(),"projects"),req.getString("key")); break;
                case "projectDuplicate": result = ProjectArchive.duplicate(new File(getNoBackupFilesDir(),"projects"),req.getString("key")); break;
                case "projectInspect": result = ProjectArchive.inspect(new File(getNoBackupFilesDir(),"projects"),req.getString("key")); break;
                case "projectBackup": try (OutputStream out = getContentResolver().openOutputStream(uri,"wt")) {
                        ProjectArchive.export(new File(getNoBackupFilesDir(),"projects"),req.getString("key"),out);
                    }
                    break;
                case "projectRestore": try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException("Backup unavailable.");
                        result = ProjectArchive.importInto(new File(getNoBackupFilesDir(),"projects"),in);
                    }
                    break;
                case "recent":
                    Uri source = recents.get(req.optString("recentId"));
                    if (source == null) throw new IOException("Reopen this package from Files.");
                    result = load(source, req);
                    break;
                case "import": case "demo": result = load(uri, req); break;
                case "close": clearProject(); break;
                case "layoutFind": result = visuals.find(archive, req.getString("term")); break;
                case "layout": result = visuals.screen(archive,path); break;
                case "sourceCatalog":
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                        Archive.copy(in, buffer, Archive.MB);
                        result = new JSONObject(buffer.toString("UTF-8"));
                    }
                    break;
                case "recipeExport": case "flowJson": case "resourcePlan": case "cardPlan": case "layoutExport":
                    byte[] data = req.getString("value").getBytes(StandardCharsets.UTF_8);
                    if (data.length > Archive.MB) throw new IOException("Layout is too large.");
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        out.write(data);
                    }
                    break;
                case "search": result = new JSONArray(archive.search(req.getString("term"))); break;
                case "read":
                    boolean original = req.optBoolean("original");
                    if (Archive.kind(path).equals("image")) {
                        byte[] bytes = archive.read(path, Archive.IMAGE, original);
                        result = "data:" + mime(bytes) + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
                    } else result = Archive.text(archive.read(path, Archive.TEXT, original));
                    break;
                case "save":
                    if (!Archive.kind(path).equals("text")) throw new IOException("Expected text.");
                    archive.save(path, req.getString("value").getBytes(StandardCharsets.UTF_8));
                    break;
                case "replace":
                    if (!Archive.kind(path).equals("image")) throw new IOException("Expected image.");
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        Archive.copy(in, bytes, Archive.IMAGE);
                        byte[] replacement = bytes.toByteArray();
                        if (!mime(replacement).equals(mime(archive.read(path, Archive.IMAGE, true))))
                            throw new IOException("Use the same image format as the original.");
                        archive.save(path, replacement);
                    }
                    break;
                case "undo": archive.edits.remove(path); break;
                case "export": case "extract":
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (op.equals("extract")) archive.write(path, out, Archive.MAX, false);
                        else archive.export(out, req.optBoolean("only"));
                    }
                    break;
                default: throw new IOException("Unknown action.");
            }
            if (op.equals("save") || op.equals("replace") || op.equals("undo")) {
                JSONObject sizes = new JSONObject();
                for (Map.Entry<String, byte[]> item : archive.edits.entrySet())
                    sizes.put(item.getKey(), item.getValue().length);
                result = sizes;
            }
            reply(req, result, null);
        } catch (SecurityException e) {
            failure(req,new IOException("Android denied access. Check the package or file permissions."));
        } catch (Exception e) { failure(req, e); }
    }

    private void ask(JSONObject req) {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20 * getResources().getDisplayMetrics().density);
        fields.setPadding(pad, pad / 2, pad, 0);
        EditText token = new EditText(this), model = new EditText(this);
        token.setHint("OpenAI API key");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        final Provider selected;
        try { selected=Provider.choose(req); }
        catch (Exception error) { failure(req,error); return; }
        String provider=selected.label;
        EditText endpoint=new EditText(this);
        if(selected==Provider.CUSTOM) {
            endpoint.setHint("Full HTTPS chat completions URL");
            endpoint.setSingleLine();
            endpoint.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            fields.addView(endpoint);
        }
        token.setHint(selected==Provider.CUSTOM?"API key if required":provider+" API key");
        model.setText(selected.defaultModel);
        model.setHint("Model ID");
        model.setSingleLine();
        fields.addView(token);
        fields.addView(model);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Send to "+provider+"?")
                .setMessage("This sends the instruction and current editor values to "+(selected==Provider.CUSTOM?"the server you enter, along with any key you provide":android.net.Uri.parse(selected.address).getHost())+". Remove private data first. API charges may apply. Your key is used once.")
                .setView(fields)
                .setOnCancelListener(d -> reply(req, null, "cancel"))
                .setNegativeButton("Cancel", (d, i) -> reply(req, null, "cancel"))
                .setPositiveButton("Send", (d, i) -> {
                    String key = token.getText().toString().trim(), id = model.getText().toString().trim();
                    String custom=endpoint.getText().toString().trim();
                    token.setText("");
                    worker.execute(() -> {
                        try { reply(req, Assistant.suggest(key, id, custom, req), null); }
                        catch (Exception e) { failure(req, e); }
                    });
                }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
}

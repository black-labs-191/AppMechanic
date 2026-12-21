package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Real local JSONL client for the Android-engine Studio CLI, when installed. */
final class AndroidStudioBridge {
    interface Events { void progress(String stage); boolean cancelled(); }
    private final Path engineRoot;
    private final String python;
    AndroidStudioBridge(Path root,String python) throws IOException {
        engineRoot=root.toAbsolutePath().normalize();
        this.python=python;
        if(!Files.isRegularFile(engineRoot.resolve("engineering/apk_engine/studio_cli.py")))
            throw new IOException("Android engine not installed at "+engineRoot+
                ". Configure the directory containing engineering/apk_engine/studio_cli.py.");
        if(python==null||python.isBlank())throw new IOException("Python executable is required.");
    }
    JSONObject run(String action,Path folder,Path source,JSONArray changes,String fingerprint,Events events) throws Exception {
        if(!Set.of("create","catalog","select","approve").contains(action))
            throw new IOException("Unsupported unattended Android CLI action: "+action);
        if(events.cancelled())throw new InterruptedException("Cancelled before starting");
        List<String> args=new ArrayList<>(List.of(python,"-u","-m","engineering.apk_engine.studio_cli",action));
        Path changesFile=null;
        if(action.equals("create")){
            if(source==null)throw new IOException("Select an original APK");
            args.add(source.toAbsolutePath().toString());
        }
        args.add(folder.toAbsolutePath().toString());
        if(action.equals("select")){
            if(changes==null||changes.length()==0)throw new IOException("Select at least one modification");
            changesFile=Files.createTempFile("appmechanic-changes-",".json");
            Files.writeString(changesFile,changes.toString(),StandardCharsets.UTF_8);
            args.add("--changes");args.add(changesFile.toString());
        }
        if(action.equals("approve")){
            if(fingerprint==null||!fingerprint.matches("[0-9a-f]{64}"))
                throw new IOException("Invalid plan fingerprint");
            args.add("--fingerprint");args.add(fingerprint);
        }
        Process process=null;
        ExecutorService reader=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"apk-studio-reader");t.setDaemon(true);return t;});
        try {
            ProcessBuilder builder=new ProcessBuilder(args).directory(engineRoot.toFile()).redirectErrorStream(true);
            builder.environment().put("PYTHONUNBUFFERED","1");
            process=builder.start();
            final Process running=process;
            Future<JSONObject> output=reader.submit(()->{
                JSONObject result=null;
                StringBuilder diagnostic=new StringBuilder();
                try(BufferedReader stream=new BufferedReader(new InputStreamReader(running.getInputStream(),StandardCharsets.UTF_8))){
                    String line;
                    while((line=stream.readLine())!=null){
                        JSONObject event;
                        try{event=new JSONObject(line);}catch(JSONException malformed){
                            if(diagnostic.length()<4096)diagnostic.append(line).append('\n');
                            continue;
                        }
                        String kind=event.optString("event");
                        if(kind.equals("progress"))events.progress(event.optString("stage","Working"));
                        else if(kind.equals("error"))
                            throw new IOException(event.optString("code","ENGINE_ERROR")+": "+
                                event.optString("message","Android engine failed")+" — "+
                                event.optString("recovery","Check the Android engine configuration."));
                        else if(kind.equals("result"))result=event.getJSONObject("data");
                    }
                }
                if(result==null)throw new IOException("Android engine returned no result. "+diagnostic);
                return result;
            });
            while(true){
                if(events.cancelled()||Thread.currentThread().isInterrupted()){
                    running.destroy();
                    if(!running.waitFor(2,TimeUnit.SECONDS))running.destroyForcibly();
                    throw new InterruptedException("Android engine operation cancelled");
                }
                try{
                    JSONObject result=output.get(150,TimeUnit.MILLISECONDS);
                    int exit=running.waitFor();
                    if(exit!=0)throw new IOException("Android engine exited with code "+exit);
                    return result;
                }catch(TimeoutException pending){/* allow cancellation */}
                catch(ExecutionException failure){
                    Throwable cause=failure.getCause();
                    if(cause instanceof Exception)throw (Exception)cause;
                    throw new IOException("Android engine failed",cause);
                }
            }
        }finally{
            if(process!=null&&process.isAlive())process.destroyForcibly();
            reader.shutdownNow();
            if(changesFile!=null)Files.deleteIfExists(changesFile);
        }
    }
}

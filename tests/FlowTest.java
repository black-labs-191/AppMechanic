package com.blacklabs.appmechanic;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.nio.file.*;
import java.util.zip.*;
import org.json.*;

public class FlowTest {
    static void reject(String input) throws Exception {
        try{Blueprint.read(input);throw new AssertionError("Invalid input accepted");}
        catch(IOException|JSONException expected){}
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory(Paths.get("out"),"builder-");
        String raw=new String(Files.readAllBytes(Paths.get("tests/flow.json")),"UTF-8");
        Blueprint.read(raw);
        reject("{invalid");
        reject(raw.replace("fieldnotes","../outside"));
        reject(raw.replace("\"target\":1","\"target\":24"));
        reject(raw.replace("\"open\"","\"script\""));
        reject(raw.replace("heading","webview"));
        reject(raw.replace("studio.flow/1","studio.flow/2"));
        reject(raw.replace("#176B63","#FX"));
        reject(raw.replace("\"type\":\"heading\"","\"type\":\"heading\",\"url\":\"x\""));
        KeyStore keys=KeyStore.getInstance("PKCS12");
        try(InputStream in=new FileInputStream(".sdk/debug.jks")){keys.load(in,"android".toCharArray());}
        try(ZipFile apk=new ZipFile("out/AppMechanic.apk")){
            byte[] template=apk.getInputStream(apk.getEntry("assets/runtime/template.axml")).readAllBytes();
            byte[] runtime=apk.getInputStream(apk.getEntry("assets/runtime/classes.dex")).readAllBytes();
            FlowPackage.build(dir.toFile(),template,runtime,raw,(PrivateKey)keys.getKey("androiddebugkey","android".toCharArray()),
                (X509Certificate)keys.getCertificate("androiddebugkey"));
        }
        try(ZipFile apk=new ZipFile(dir.resolve("app.apk").toFile())){
            if(!new String(apk.getInputStream(apk.getEntry("assets/project.json")).readAllBytes(),"UTF-8").equals(raw))
                throw new AssertionError("Wrong project");
        }
        System.out.println(dir.resolve("app.apk"));
    }
}

package com.blacklabs.appmechanic;

import java.io.IOException;
import java.nio.file.*;
import java.util.Arrays;

public class DesktopTest {
    public static void main(String[] args) throws Exception {
        Path output=Files.createTempDirectory(Path.of("out"),"desktop-").resolve("test.apk");
        Path store=Path.of(".sdk/debug.jks");
        String data=Desktop.read(Path.of("out/flow-edited.json"));
        try{Desktop.build(data,store,"bad-password".toCharArray(),output);throw new AssertionError("Incorrect password accepted");}
        catch(IOException expected){}
        if(Files.exists(output))throw new AssertionError("Unexpected output");
        char[] password="android".toCharArray();
        Desktop.build(data,store,password,output);
        if(!Arrays.equals(password,new char[7]))throw new AssertionError("Password not cleared");
        byte[] first=Files.readAllBytes(output);
        try{Desktop.build(data,store,"android".toCharArray(),output);throw new AssertionError("Overwrite");}
        catch(IOException expected){}
        if(!Arrays.equals(first,Files.readAllBytes(output)))throw new AssertionError("Original changed");
        System.out.println(output);
    }
}

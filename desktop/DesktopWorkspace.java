package com.blacklabs.appmechanic;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Local project workspace: non-destructive imports, history and portable exports. */
final class DesktopWorkspace {
    private final Path root;
    DesktopWorkspace(Path root) throws IOException {
        this.root=root.toAbsolutePath().normalize();
        Files.createDirectories(this.root);
    }
    private static String id(String name) {
        String s=name.replaceAll("[^a-zA-Z0-9._-]","_");
        if(s.isEmpty()||s.equals(".")||s.equals(".."))throw new IllegalArgumentException("Invalid project name");
        return s;
    }
    private Path folder(String name) throws IOException {
        Path path=root.resolve(id(name)).normalize();
        if(!path.getParent().equals(root)||Files.isSymbolicLink(path))throw new IOException("Unsafe project path");
        return path;
    }
    List<String> list() throws IOException {
        List<String> names=new ArrayList<>();
        try(DirectoryStream<Path> dirs=Files.newDirectoryStream(root)){
            for(Path p:dirs)if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)&&
                Files.isRegularFile(p.resolve("project.json"),LinkOption.NOFOLLOW_LINKS))names.add(p.getFileName().toString());
        }
        Collections.sort(names);
        return names;
    }
    String load(String name) throws Exception {return Desktop.read(folder(name).resolve("project.json"));}
    void save(String name,String data) throws Exception {
        Blueprint.read(data);
        Path dir=folder(name);
        Files.createDirectories(dir);
        Path project=dir.resolve("project.json");
        if(Files.isSymbolicLink(project))throw new IOException("Symbolic project file");
        if(Files.exists(project)){
            String previous=Desktop.read(project);
            if(previous.equals(data))return;
            Path revisions=dir.resolve("revisions");
            if(Files.isSymbolicLink(revisions))throw new IOException("Unsafe revision directory");
            Files.createDirectories(revisions);
            String stamp=java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());
            Files.writeString(revisions.resolve(stamp+"-"+UUID.randomUUID()+".json"),previous,StandardOpenOption.CREATE_NEW);
        }
        Path temp=Files.createTempFile(dir,".project-",".tmp");
        try{
            Files.writeString(temp,data);
            try{Files.move(temp,project,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,project,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
    List<String> revisions(String name) throws IOException {
        Path dir=folder(name).resolve("revisions");
        List<String> result=new ArrayList<>();
        if(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))try(DirectoryStream<Path> files=Files.newDirectoryStream(dir,"*.json")){
            for(Path file:files)if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))result.add(file.getFileName().toString());
        }
        result.sort(Collections.reverseOrder());
        return result;
    }
    String revision(String name,String revision) throws Exception {
        if(!revision.matches("[a-zA-Z0-9._-]+\\.json"))throw new IOException("Invalid revision");
        Path revisions=folder(name).resolve("revisions");
        if(Files.isSymbolicLink(revisions))throw new IOException("Unsafe revision directory");
        return Desktop.read(revisions.resolve(revision));
    }
    void exportProject(String name,Path output) throws Exception {
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new IOException("Export target exists");
        String data=load(name);
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(output,StandardOpenOption.CREATE_NEW))){
            zip.putNextEntry(new ZipEntry("project.json"));
            zip.write(data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }catch(Exception error){Files.deleteIfExists(output);throw error;}
    }
    String importProject(Path input,String requestedName) throws Exception {
        if(!Files.isRegularFile(input,LinkOption.NOFOLLOW_LINKS)||Files.size(input)>1024*1024)
            throw new IOException("Project archive exceeds 1 MiB");
        String data=null;
        try(ZipFile zip=new ZipFile(input.toFile())){
            Enumeration<? extends ZipEntry> entries=zip.entries();
            int count=0;
            while(entries.hasMoreElements()){
                ZipEntry entry=entries.nextElement();
                if(++count>8)throw new IOException("Too many archive entries");
                if(!entry.getName().equals("project.json"))throw new IOException("Unexpected archive entry");
                if(data!=null||entry.getSize()<0||entry.getSize()>Blueprint.MAX)throw new IOException("Invalid project entry");
                try(InputStream stream=zip.getInputStream(entry)){
                    byte[] bytes=stream.readNBytes(Blueprint.MAX+1);
                    if(bytes.length>Blueprint.MAX)throw new IOException("Project exceeds size limit");
                    data=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
                }
            }
        }
        if(data==null)throw new IOException("Missing project.json");
        Blueprint.read(data);
        if(Files.exists(folder(requestedName)))throw new IOException("Project already exists");
        save(requestedName,data);
        return data;
    }
}

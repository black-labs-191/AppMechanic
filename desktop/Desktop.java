package com.blacklabs.appmechanic;

import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Enumeration;
import javax.swing.*;
import org.json.JSONObject;

/** Local desktop client and noninteractive validation mode for studio.flow/1 files. */
public final class Desktop {
    private static byte[] resource(String name) throws IOException {
        try(InputStream in=Desktop.class.getResourceAsStream("/runtime/"+name)){
            if(in==null)throw new IOException("Missing runtime resource "+name);
            return in.readAllBytes();
        }
    }
    static String read(Path source) throws Exception {
        if(!Files.isRegularFile(source)||Files.size(source)>Blueprint.MAX)throw new IOException("Select a project up to 192 KiB.");
        String raw=Files.readString(source);
        Blueprint.read(raw);
        return raw;
    }
    static String summary(String data) throws Exception {
        JSONObject p=Blueprint.read(data);
        return "Validated studio.local."+p.getString("id")+"  •  "+p.getJSONArray("pages").length()+" screens";
    }
    static String build(String data,Path store,char[] password,Path destination) throws Exception {
        try{
            Blueprint.read(data);
            if(Files.exists(destination))throw new IOException("Choose a new output file. Existing files are protected.");
            KeyStore ks=KeyStore.getInstance("PKCS12");
            try(InputStream in=Files.newInputStream(store)){ks.load(in,password);}
            Enumeration<String> names=ks.aliases();
            String alias=null;
            while(names.hasMoreElements()){
                String candidate=names.nextElement();
                if(ks.isKeyEntry(candidate)){
                    if(alias!=null)throw new IOException("Select a single-key development keystore.");
                    alias=candidate;
                }
            }
            if(alias==null)throw new IOException("No development key in this keystore.");
            PrivateKey key=(PrivateKey)ks.getKey(alias,password);
            Path stage=Files.createTempDirectory(destination.toAbsolutePath().getParent(),".studio-");
            try{
                FlowPackage.build(stage.toFile(),resource("template.axml"),resource("classes.dex"),data,key,
                    (X509Certificate)ks.getCertificate(alias));
                Path apk=stage.resolve("app.apk");
                String hash=FlowPackage.hash(apk.toFile());
                Files.move(apk,destination);
                return "Verified "+destination+"  •  SHA-256 "+hash;
            }finally{
                Files.deleteIfExists(stage.resolve("unsigned.apk"));
                Files.deleteIfExists(stage.resolve("app.apk"));
                Files.deleteIfExists(stage);
            }
        }finally{Arrays.fill(password,'\0');}
    }

    /** Offline, read-only APK inventory. No APK code is executed. */
    static String inspectApk(Path source) throws Exception {
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("Choose a regular APK file.");
        long bytes=Files.size(source);
        if(bytes==0||bytes>512L*1024*1024)throw new IOException("APK must be between 1 byte and 512 MiB.");
        int entries=0,dex=0,resources=0,nativeLibraries=0;
        long expanded=0;
        boolean manifest=false;
        java.util.HashSet<String> names=new java.util.HashSet<>();
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(source.toFile())){
            Enumeration<? extends java.util.zip.ZipEntry> all=zip.entries();
            while(all.hasMoreElements()){
                java.util.zip.ZipEntry entry=all.nextElement();
                String name=entry.getName();
                if(name==null||name.startsWith("/")||name.contains("\\")||name.contains("../")
                    ||name.equals("..")||!names.add(name))
                    throw new IOException("Unsafe or duplicate APK entry.");
                if(++entries>25000)throw new IOException("Too many APK entries.");
                long size=entry.getSize();
                if(size<0||size>512L*1024*1024)throw new IOException("Unknown or excessive entry size.");
                expanded+=size;
                if(expanded>1024L*1024*1024)throw new IOException("APK uncompressed data exceeds 1 GiB.");
                if(entry.isDirectory())continue;
                if(name.equals("AndroidManifest.xml"))manifest=true;
                if(name.matches("classes([0-9]+)?\\.dex"))dex++;
                if(name.startsWith("res/")||name.equals("resources.arsc"))resources++;
                if(name.startsWith("lib/")&&name.endsWith(".so"))nativeLibraries++;
            }
        }
        if(!manifest)throw new IOException("Missing AndroidManifest.xml.");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=Files.newInputStream(source)){
            byte[] buffer=new byte[32768];int n;
            while((n=in.read(buffer))!=-1)digest.update(buffer,0,n);
        }
        StringBuilder hash=new StringBuilder();
        for(byte value:digest.digest())hash.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
        return "APK inventory (read-only)\\nFile: "+source.getFileName()+
            "\\nSize: "+bytes+" bytes\\nEntries: "+entries+
            "\\nDEX files: "+dex+"\\nResource entries: "+resources+
            "\\nNative libraries: "+nativeLibraries+
            "\\nSHA-256: "+hash+"\\nNo APK code was executed.";
    }

    /** Browse archive members without extracting or executing any contents. */
    static String listApkEntries(Path source,String filter) throws Exception {
        inspectApk(source);
        String needle=filter==null?"":filter.trim().toLowerCase(java.util.Locale.ROOT);
        StringBuilder report=new StringBuilder("APK contents: ").append(source.getFileName()).append('\n');
        int matched=0;
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(source.toFile())){
            Enumeration<? extends java.util.zip.ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()){
                java.util.zip.ZipEntry entry=entries.nextElement();
                if(entry.isDirectory()||!entry.getName().toLowerCase(java.util.Locale.ROOT).contains(needle))continue;
                report.append(entry.getName()).append("  (").append(entry.getSize()).append(" bytes)\n");
                matched++;
            }
        }
        return report.append("\nMatching files: ").append(matched).toString();
    }

    /** Extract one explicitly selected archive entry; never overwrite an existing file. */
    static long extractApkEntry(Path source,String entryName,Path destination) throws Exception {
        if(entryName==null||entryName.isEmpty()||entryName.startsWith("/")||
            entryName.contains("\\")||entryName.contains("../")||entryName.equals(".."))
            throw new IOException("Unsafe APK entry name.");
        inspectApk(source);
        if(Files.exists(destination,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Destination already exists. Choose a new file.");
        Path parent=destination.toAbsolutePath().getParent();
        if(parent==null||!Files.isDirectory(parent,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Choose an existing output folder.");
        try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(source.toFile())){
            java.util.zip.ZipEntry entry=zip.getEntry(entryName);
            if(entry==null||entry.isDirectory())throw new IOException("APK file not found.");
            long limit=128L*1024*1024;
            if(entry.getSize()<0||entry.getSize()>limit)throw new IOException("Entry exceeds 128 MiB.");
            long total=0;
            boolean created=false;
            try(InputStream input=zip.getInputStream(entry)){
                try(OutputStream output=Files.newOutputStream(destination,
                    StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
                    created=true;
                    byte[] buffer=new byte[32768];int n;
                    while((n=input.read(buffer))!=-1){
                        total+=n;
                        if(total>limit)throw new IOException("Entry exceeds 128 MiB.");
                        output.write(buffer,0,n);
                    }
                }
            }catch(Exception failure){
                if(created)Files.deleteIfExists(destination);
                throw failure;
            }
            if(total!=entry.getSize()){
                Files.deleteIfExists(destination);
                throw new IOException("Extracted size differs from archive metadata.");
            }
            return total;
        }
    }

    private void showApkContents() throws Exception {
        Path source=pick("Browse APK contents (read-only)",false);
        if(source==null)return;
        String filter=JOptionPane.showInputDialog(window,"Filter entry names (optional):","APK file browser",JOptionPane.QUESTION_MESSAGE);
        if(filter==null)return;
        JTextArea listing=new JTextArea(listApkEntries(source,filter),24,85);
        listing.setEditable(false);
        listing.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        listing.setCaretPosition(0);
        JButton extract=new JButton("Extract one file");
        extract.addActionListener(e->{
            String entry=JOptionPane.showInputDialog(window,"Exact entry name from the list:","Extract APK file",JOptionPane.QUESTION_MESSAGE);
            if(entry==null)return;
            Path destination=pick("Save extracted file (new file only)",true);
            if(destination==null)return;
            try{
                long bytes=extractApkEntry(source,entry,destination);
                status.setText("Extracted "+bytes+" bytes to "+destination);
            }catch(Exception error){status.setText("Extraction failed · "+error.getMessage());}
        });
        JButton copy=new JButton("Copy inventory");
        JPanel panel=new JPanel(new BorderLayout(6,6));
        panel.add(new JScrollPane(listing),BorderLayout.CENTER);
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEADING));
        tools.add(copy);tools.add(extract);
        panel.add(tools,BorderLayout.SOUTH);
        copy.addActionListener(e->{
            java.awt.datatransfer.StringSelection selection=new java.awt.datatransfer.StringSelection(listing.getText());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection,null);
        });
        JOptionPane.showMessageDialog(window,panel,"APK file browser",JOptionPane.PLAIN_MESSAGE);
    }

    private final JFrame window=new JFrame("AppMechanic   /   Visual projects");
    private final JTextArea editor=new JTextArea();
    private final JTextArea status=new JTextArea("Open a visual project JSON exported from AppMechanic.",3,70);
    private final JFileChooser files=new JFileChooser();
    private final JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEADING,8,10));
    private boolean dirty;
    private Path pick(String title,boolean save){
        files.setDialogTitle(title);
        files.setSelectedFile(new File(""));
        int result=save?files.showSaveDialog(window):files.showOpenDialog(window);
        return result==JFileChooser.APPROVE_OPTION?files.getSelectedFile().toPath():null;
    }
    private boolean discard(){
        return !dirty||JOptionPane.showConfirmDialog(window,"Discard unsaved edits?","Project",
            JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    private interface Action {void run() throws Exception;}
    private void action(String title,Action work){
        JButton button=new JButton(title);
        button.addActionListener(e->{
            try{work.run();}catch(Exception error){status.setText("Error · "+error.getMessage());}
        });
        actions.add(button);
    }
    private void sign() throws Exception {
        String data=editor.getText();
        status.setText(summary(data));
        Path store=pick("Select a development PKCS12 keystore",false);
        if(store==null)return;
        Path output=pick("New APK file (include .apk)",true);
        if(output==null)return;
        JPasswordField field=new JPasswordField();
        if(JOptionPane.showConfirmDialog(window,field,"Keystore password · sign this APK?",
                JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        char[] password=field.getPassword();field.setText("");
        for(Component c:actions.getComponents())c.setEnabled(false);
        status.setText("Packaging, signing and verifying…");
        new SwingWorker<String,Void>(){
            protected String doInBackground() throws Exception {return build(data,store,password,output);}
            protected void done(){
                try{status.setText(get());}catch(Exception error){status.setText("Build failed · "+error.getMessage());}
                for(Component c:actions.getComponents())c.setEnabled(true);
            }
        }.execute();
    }
    private void open(){
        editor.setFont(new Font(Font.MONOSPACED,Font.PLAIN,15));
        editor.setMargin(new Insets(16,16,16,16));
        editor.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){dirty=true;}
            public void removeUpdate(javax.swing.event.DocumentEvent e){dirty=true;}
            public void changedUpdate(javax.swing.event.DocumentEvent e){dirty=true;}
        });
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);
        status.setBackground(new Color(227,246,241));status.setMargin(new Insets(10,15,10,15));
        action("Open JSON",()->{
            if(!discard())return;
            Path source=pick("Open project",false);
            if(source==null)return;
            String raw=read(source);
            editor.setText(Blueprint.read(raw).toString(2));editor.setCaretPosition(0);
            dirty=false;status.setText(summary(raw));
        });
        action("Validate",()->status.setText(summary(editor.getText())));
        action("Browse APK files",this::showApkContents);
        action("Inspect APK",()->{
            Path source=pick("Select APK to inspect (read-only)",false);
            if(source!=null)status.setText(inspectApk(source));
        });
        action("Format",()->editor.setText(Blueprint.read(editor.getText()).toString(2)));
        action("Save a copy",()->{
            String raw=editor.getText();
            Blueprint.read(raw);
            Path file=pick("New JSON file",true);
            if(file!=null){Files.writeString(file,raw,StandardOpenOption.CREATE_NEW);dirty=false;status.setText("Saved "+file);}
        });
        action("Sign and build APK",this::sign);
        window.add(actions,BorderLayout.NORTH);window.add(new JScrollPane(editor));window.add(status,BorderLayout.SOUTH);
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter(){
            public void windowClosing(java.awt.event.WindowEvent e){if(discard())window.dispose();}
        });
        window.setSize(880,680);window.setLocationRelativeTo(null);window.setVisible(true);
    }
    public static void main(String[] args) throws Exception {
        if(args.length==0){SwingUtilities.invokeLater(()->new Desktop().open());return;}
        if(args.length==2 && "--check".equals(args[0])){System.out.println(summary(read(Path.of(args[1]))));return;}
        if(args.length==2 && "--inspect-apk".equals(args[0])){System.out.println(inspectApk(Path.of(args[1])));return;}
        if(args.length==2 && "--list-apk".equals(args[0])){
            System.out.println(listApkEntries(Path.of(args[1]),""));return;
        }
        if(args.length==3 && "--list-apk".equals(args[0])){
            System.out.println(listApkEntries(Path.of(args[1]),args[2]));return;
        }
        if(args.length==4 && "--extract-apk".equals(args[0])){
            long bytes=extractApkEntry(Path.of(args[1]),args[2],Path.of(args[3]));
            System.out.println("Extracted "+bytes+" bytes to "+args[3]);return;
        }
        if(args.length==4 && "--build".equals(args[0])){
            if(System.console()==null)throw new IOException("Interactive terminal required for the keystore password");
            System.out.println(build(read(Path.of(args[1])),Path.of(args[2]),System.console().readPassword("Key password: "),Path.of(args[3])));
            return;
        }
        throw new IOException("Use --check project.json, --inspect-apk file.apk, --list-apk file.apk [filter], --extract-apk file.apk entry output, or --build project.json key.p12 output.apk");
    }
}

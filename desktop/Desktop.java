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
        if(args.length==4 && "--build".equals(args[0])){
            if(System.console()==null)throw new IOException("Interactive terminal required for the keystore password");
            System.out.println(build(read(Path.of(args[1])),Path.of(args[2]),System.console().readPassword("Key password: "),Path.of(args[3])));
            return;
        }
        throw new IOException("Use --check project.json or --build project.json key.p12 output.apk");
    }
}

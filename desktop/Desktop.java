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

    private void selectApk(Path source) throws Exception {
        String inventory=inspectApk(source);
        apkBrowser.load(source);
        selectedApk=source;
        apkProjectFolder=null;apkProjectId=null;apkRevisionId=null;pendingApkFingerprint=null;
        if(workspaceTabs!=null)workspaceTabs.setSelectedComponent(apkBrowser);
        status.setText(inventory+"\nStudio project remains separate; APK contents are read-only.");
    }
    private void showApkContents() throws Exception {
        Path source=pick("Browse APK contents (read-only)",false);
        if(source==null)return;
        selectApk(source);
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

    /** Safe desktop visual preview for the portable Studio project format. */
    private void previewProject() throws Exception {
        JSONObject data=Blueprint.read(editor.getText());
        javax.swing.JDialog dialog=new javax.swing.JDialog(window,"Studio visual preview",false);
        dialog.setSize(450,730);
        dialog.setLocationRelativeTo(window);
        JPanel root=new JPanel(new BorderLayout());
        Color background=Color.decode(data.getString("background"));
        Color accent=Color.decode(data.getString("accent"));
        JPanel screen=new JPanel();
        screen.setBackground(background);
        screen.setLayout(new BoxLayout(screen,BoxLayout.Y_AXIS));
        screen.setBorder(BorderFactory.createEmptyBorder(18,18,18,18));
        int[] currentPage={0},counter={0};
        java.util.ArrayDeque<Integer> back=new java.util.ArrayDeque<>();
        Runnable[] draw={null};
        draw[0]=()->{
            try{
                screen.removeAll();
                org.json.JSONArray pages=data.getJSONArray("pages");
                JSONObject page=pages.getJSONObject(currentPage[0]);
                JLabel title=new JLabel(page.getString("title"));
                title.setFont(title.getFont().deriveFont(Font.BOLD,22f));
                title.setAlignmentX(Component.LEFT_ALIGNMENT);
                screen.add(title);screen.add(Box.createVerticalStrut(18));
                org.json.JSONArray items=page.getJSONArray("items");
                for(int i=0;i<items.length();i++){
                    JSONObject item=items.getJSONObject(i);
                    String type=item.getString("type"),label=item.optString("text","");
                    JComponent component;
                    switch(type){
                        case "button":{
                            JButton button=new JButton(label);
                            button.setBackground(accent);
                            button.setForeground(contrastText(accent));
                            button.addActionListener(e->{
                                String action=item.optString("action","count");
                                if(action.equals("open")){
                                    back.push(currentPage[0]);currentPage[0]=item.optInt("target",0);draw[0].run();
                                }else if(action.equals("back")){
                                    if(!back.isEmpty()){currentPage[0]=back.pop();draw[0].run();}
                                }else if(action.equals("dialog")){
                                    JOptionPane.showMessageDialog(dialog,item.optString("message",""));
                                }else{counter[0]++;button.setText(label+" ("+counter[0]+")");}
                            });
                            component=button;break;
                        }
                        case "field":component=new JTextField(label,20);break;
                        case "switch":component=new JCheckBox(label);break;
                        case "check":component=new JCheckBox(label);break;
                        case "slider":component=new JSlider(0,100,item.optInt("value",50));break;
                        case "progress":component=new JProgressBar(0,100);
                            ((JProgressBar)component).setValue(item.optInt("value",50));break;
                        case "divider":component=new JSeparator();break;
                        case "space":{
                            JPanel gap=new JPanel();gap.setOpaque(false);
                            gap.setPreferredSize(new Dimension(10,Math.max(8,item.optInt("padding",16))));
                            component=gap;break;
                        }
                        default:{
                            JLabel text=new JLabel("<html>"+escapeHtml(label).replace("\n","<br>")+"</html>");
                            text.setFont(text.getFont().deriveFont(type.equals("heading")?Font.BOLD:Font.PLAIN,
                                (float)item.optInt("size",type.equals("heading")?24:15)));
                            component=text;
                        }
                    }
                    if(item.has("color")&&component instanceof JLabel)
                        ((JLabel)component).setForeground(Color.decode(item.getString("color")));
                    component.setAlignmentX(Component.LEFT_ALIGNMENT);
                    screen.add(component);
                    screen.add(Box.createVerticalStrut(10));
                }
                screen.revalidate();screen.repaint();
            }catch(Exception error){status.setText("Preview failed · "+error.getMessage());}
        };
        JButton backButton=new JButton("Back");
        backButton.addActionListener(e->{if(!back.isEmpty()){currentPage[0]=back.pop();draw[0].run();}});
        JButton close=new JButton("Close");
        close.addActionListener(e->dialog.dispose());
        JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEADING));
        bar.add(backButton);bar.add(close);
        root.add(bar,BorderLayout.NORTH);
        root.add(new JScrollPane(screen),BorderLayout.CENTER);
        dialog.setContentPane(root);
        draw[0].run();
        dialog.setVisible(true);
    }
    private static Color contrastText(Color background){
        double brightness=(background.getRed()*299.0+background.getGreen()*587.0+
            background.getBlue()*114.0)/1000.0;
        return brightness>=150?new Color(24,33,48):Color.WHITE;
    }
    private static String escapeHtml(String input){
        return input.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
            .replace("\"","&quot;").replace("'","&#39;");
    }

    /** Guided JSON edits share the Android portable-project validator. */
    private void editProject() throws Exception {
        JSONObject data=Blueprint.read(editor.getText());
        String[] options={"Rename app","Change theme colors","Rename screen","Add screen",
            "Add text","Add button","Remove last control"};
        Object choice=JOptionPane.showInputDialog(window,"Choose an edit","Visual project editor",
            JOptionPane.PLAIN_MESSAGE,null,options,options[0]);
        if(choice==null)return;
        String op=choice.toString();
        org.json.JSONArray pages=data.getJSONArray("pages");
        int pageIndex=0;
        if(!op.equals("Rename app")&&!op.equals("Change theme colors")&&!op.equals("Add screen")){
            String[] names=new String[pages.length()];
            for(int i=0;i<names.length;i++)names[i]=(i+1)+". "+pages.getJSONObject(i).getString("title");
            Object selectedPage=JOptionPane.showInputDialog(window,"Choose screen","Project editor",
                JOptionPane.PLAIN_MESSAGE,null,names,names[0]);
            if(selectedPage==null)return;
            pageIndex=java.util.Arrays.asList(names).indexOf(selectedPage.toString());
        }
        JSONObject page=pages.getJSONObject(pageIndex);
        org.json.JSONArray items=page.getJSONArray("items");
        String input=null;
        if(!op.equals("Remove last control")){
            String previous=op.equals("Rename app")?data.getString("name"):
                op.equals("Rename screen")?page.getString("title"):"";
            input=JOptionPane.showInputDialog(window,
                op.equals("Change theme colors")?"Enter accent and background (#RRGGBB,#RRGGBB)":op,
                op.equals("Change theme colors")?data.getString("accent")+","+data.getString("background"):previous);
            if(input==null)return;
            input=input.trim();
        }
        switch(op){
            case "Rename app":data.put("name",input);break;
            case "Change theme colors":{
                String[] colors=input.split(",",-1);
                if(colors.length!=2)throw new IOException("Provide two comma-separated hex colors.");
                data.put("accent",colors[0].trim());data.put("background",colors[1].trim());break;
            }
            case "Rename screen":page.put("title",input);break;
            case "Add screen":{
                pages.put(new JSONObject().put("title",input).put("items",new org.json.JSONArray()));break;
            }
            case "Add text":{
                items.put(new JSONObject().put("type","text").put("text",input));break;
            }
            case "Add button":{
                String[] actions={"count","back","dialog","open"};
                Object selectedAction=JOptionPane.showInputDialog(window,"On tap","Button action",
                    JOptionPane.PLAIN_MESSAGE,null,actions,actions[0]);
                if(selectedAction==null)return;
                String action=selectedAction.toString();
                JSONObject item=new JSONObject().put("type","button").put("text",input).put("action",action);
                if(action.equals("dialog")){
                    String message=JOptionPane.showInputDialog(window,"Dialog message","Hello");
                    if(message==null)return;
                    item.put("message",message);
                }
                if(action.equals("open")){
                    String[] targets=new String[pages.length()];
                    for(int i=0;i<targets.length;i++)targets[i]=(i+1)+". "+pages.getJSONObject(i).getString("title");
                    Object target=JOptionPane.showInputDialog(window,"Target screen","Navigation",
                        JOptionPane.PLAIN_MESSAGE,null,targets,targets[0]);
                    if(target==null)return;
                    item.put("target",java.util.Arrays.asList(targets).indexOf(target.toString()));
                }
                items.put(item);break;
            }
            case "Remove last control":{
                if(items.length()==0)throw new IOException("This screen has no controls.");
                int answer=JOptionPane.showConfirmDialog(window,"Remove the final control on this screen?",
                    "Confirm edit",JOptionPane.YES_NO_OPTION);
                if(answer!=JOptionPane.YES_OPTION)return;
                items.remove(items.length()-1);break;
            }
            default:throw new IOException("Unknown editor operation.");
        }
        String revised=data.toString(2);
        Blueprint.read(revised);
        checkpointEditor();
        editor.setText(revised);
        status.setText("Project updated · "+summary(revised)+" · Save a copy to keep it.");
    }

    private void editSelectedControl() throws Exception {
        JSONObject data=Blueprint.read(editor.getText());
        org.json.JSONArray pages=data.getJSONArray("pages");
        String[] screenNames=new String[pages.length()];
        for(int i=0;i<screenNames.length;i++)screenNames[i]=(i+1)+". "+pages.getJSONObject(i).getString("title");
        Object screen=JOptionPane.showInputDialog(window,"Screen","Control properties",JOptionPane.PLAIN_MESSAGE,
            null,screenNames,screenNames[0]);
        if(screen==null)return;
        int pageIndex=java.util.Arrays.asList(screenNames).indexOf(screen.toString());
        org.json.JSONArray items=pages.getJSONObject(pageIndex).getJSONArray("items");
        if(items.length()==0)throw new IOException("Screen has no controls");
        String[] labels=new String[items.length()];
        for(int i=0;i<labels.length;i++){
            JSONObject item=items.getJSONObject(i);
            labels[i]=(i+1)+". "+item.getString("type")+" · "+item.optString("text","");
        }
        Object selected=JOptionPane.showInputDialog(window,"Control","Control properties",JOptionPane.PLAIN_MESSAGE,
            null,labels,labels[0]);
        if(selected==null)return;
        int index=java.util.Arrays.asList(labels).indexOf(selected.toString());
        JSONObject item=items.getJSONObject(index);
        String[] operations={"Edit text","Move up","Move down","Duplicate","Remove"};
        Object operation=JOptionPane.showInputDialog(window,"Change selected control","Control properties",
            JOptionPane.PLAIN_MESSAGE,null,operations,operations[0]);
        if(operation==null)return;
        switch(operation.toString()){
            case "Edit text":{
                String text=JOptionPane.showInputDialog(window,"Control text",item.optString("text",""));
                if(text==null)return;
                item.put("text",text);break;
            }
            case "Move up":
            case "Move down":{
                int target=index+(operation.equals("Move up")?-1:1);
                if(target<0||target>=items.length())throw new IOException("Control is already at the edge");
                Object adjacent=items.get(target);
                items.put(target,new JSONObject(item.toString()));
                items.put(index,adjacent);break;
            }
            case "Duplicate":{
                org.json.JSONArray updated=new org.json.JSONArray();
                for(int i=0;i<items.length();i++){
                    updated.put(items.get(i));
                    if(i==index)updated.put(new JSONObject(item.toString()));
                }
                pages.getJSONObject(pageIndex).put("items",updated);break;
            }
            case "Remove":{
                if(JOptionPane.showConfirmDialog(window,"Remove selected control?","Confirm",
                    JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
                items.remove(index);break;
            }
            default:throw new IOException("Unknown operation");
        }
        String revised=data.toString(2);
        Blueprint.read(revised);
        checkpointEditor();editor.setText(revised);
        status.setText("Control updated. Save the project to keep changes.");
    }
    private final java.util.ArrayDeque<String> editHistory=new java.util.ArrayDeque<>();
    private void checkpointEditor(){
        String previous=editor.getText();
        if(previous.isBlank())return;
        editHistory.push(previous);
        while(editHistory.size()>30)editHistory.removeLast();
    }
    private void newProject() throws Exception {
        if(activeTask!=null&&!activeTask.isDone())throw new IOException("Wait for the current operation to finish.");
        if(!discard())return;
        String name=JOptionPane.showInputDialog(window,"Application name","New Studio project",
            JOptionPane.QUESTION_MESSAGE);
        if(name==null)return;
        name=name.trim();
        String id=JOptionPane.showInputDialog(window,"Lowercase package suffix (3–48 characters)",
            "my_app");
        if(id==null)return;
        JSONObject data=new JSONObject().put("format","studio.flow/1").put("id",id.trim())
            .put("name",name).put("accent","#176B63").put("background","#F4F8FA");
        org.json.JSONArray controls=new org.json.JSONArray()
            .put(new JSONObject().put("type","heading").put("text",name))
            .put(new JSONObject().put("type","text").put("text","Your first screen"));
        data.put("pages",new org.json.JSONArray()
            .put(new JSONObject().put("title","Home").put("items",controls)));
        String value=data.toString(2);
        Blueprint.read(value);
        editHistory.clear();workspaceName=null;
        editor.setText(value);editor.setCaretPosition(0);
        dirty=true;status.setText("New Studio project created. Save a copy to keep it.");
    }
    private void undoProject(){
        if(editHistory.isEmpty()){status.setText("No previous project revision.");return;}
        String previous=editHistory.pop();
        editor.setText(previous);
        dirty=true;status.setText("Previous project revision restored.");
    }

    private final DesktopWorkspace workspace;
    private String workspaceName;
    private Desktop() {
        try { workspace=new DesktopWorkspace(Path.of(System.getProperty("user.home"),".appmechanic","projects")); }
        catch(IOException error) { throw new UncheckedIOException(error); }
    }
    private void workspaceSave() throws Exception {
        String name=workspaceName;
        if(name==null) {
            name=JOptionPane.showInputDialog(window,"Workspace project name","Save to workspace",JOptionPane.QUESTION_MESSAGE);
            if(name==null)return;
        }
        workspace.save(name,editor.getText());
        workspaceName=name;
        dirty=false;
        status.setText("Workspace saved: "+name);
    }
    private void workspaceOpen() throws Exception {
        java.util.List<String> names=workspace.list();
        if(names.isEmpty())throw new IOException("No saved workspace projects");
        Object selected=JOptionPane.showInputDialog(window,"Choose a project","Workspace",JOptionPane.PLAIN_MESSAGE,
            null,names.toArray(),names.get(0));
        if(selected==null)return;
        if(activeTask!=null&&!activeTask.isDone())throw new IOException("Wait for the current operation to finish.");
        if(!discard())return;
        String name=selected.toString();
        String data=workspace.load(name);
        editHistory.clear();
        editor.setText(Blueprint.read(data).toString(2));
        editor.setCaretPosition(0);
        workspaceName=name;dirty=false;status.setText("Workspace: "+name);
    }
    private void workspaceHistory() throws Exception {
        if(workspaceName==null)throw new IOException("Open a workspace project first");
        java.util.List<String> history=workspace.revisions(workspaceName);
        if(history.isEmpty())throw new IOException("No saved revisions");
        Object selected=JOptionPane.showInputDialog(window,"Restore a previous revision into the editor",
            "Project history",JOptionPane.PLAIN_MESSAGE,null,history.toArray(),history.get(0));
        if(selected==null)return;
        String data=workspace.revision(workspaceName,selected.toString());
        int confirm=JOptionPane.showConfirmDialog(window,
            "Load this revision into the editor? Current unsaved changes will remain available through Undo.",
            "Restore revision",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE);
        if(confirm!=JOptionPane.YES_OPTION)return;
        String current=editor.getText();
        if(!current.isBlank())Blueprint.read(current);
        checkpointEditor();
        editor.setText(Blueprint.read(data).toString(2));dirty=true;
        status.setText("Revision restored in editor (not yet saved). Undo is available; save creates a revision.");
    }
    private void browseWorkspace() throws Exception {
        java.util.List<String> names=workspace.list();
        if(names.isEmpty())throw new IOException("Workspace is empty");
        DefaultListModel<String> projectModel=new DefaultListModel<>();
        for(String name:names)projectModel.addElement(name);
        JList<String> projects=new JList<>(projectModel);
        JTextField search=new JTextField();
        search.setToolTipText("Search saved projects by name");
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            private void update(){
                String query=search.getText().trim().toLowerCase(java.util.Locale.ROOT);
                projectModel.clear();
                for(String name:names)
                    if(name.toLowerCase(java.util.Locale.ROOT).contains(query))projectModel.addElement(name);
                if(!projectModel.isEmpty())projects.setSelectedIndex(0);
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e){update();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){update();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){update();}
        });
        projects.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        projects.setSelectedIndex(0);
        JTextArea info=new JTextArea(8,60);info.setEditable(false);
        projects.addListSelectionListener(e->{
            if(e.getValueIsAdjusting()||projects.getSelectedValue()==null)return;
            try{
                String name=projects.getSelectedValue();
                JSONObject data=Blueprint.read(workspace.load(name));
                info.setText("Project: "+name+"\nApplication: "+data.getString("name")+
                    "\nPackage suffix: "+data.getString("id")+
                    "\nScreens: "+data.getJSONArray("pages").length()+
                    "\nSaved revisions: "+workspace.revisions(name).size());
            }catch(Exception ex){info.setText(ex.getMessage());}
        });
        projects.setSelectedIndex(0);
        JPanel projectList=new JPanel(new BorderLayout(4,4));
        projectList.add(search,BorderLayout.NORTH);
        projectList.add(new JScrollPane(projects),BorderLayout.CENTER);
        JSplitPane panel=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,projectList,new JScrollPane(info));
        panel.setResizeWeight(.4);panel.setPreferredSize(new Dimension(740,340));
        int answer=JOptionPane.showConfirmDialog(window,panel,"Workspace project explorer",
            JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
        if(answer!=JOptionPane.OK_OPTION||projects.getSelectedValue()==null||!discard())return;
        String name=projects.getSelectedValue();
        String json=workspace.load(name);
        editHistory.clear();editor.setText(Blueprint.read(json).toString(2));
        workspaceName=name;dirty=false;status.setText("Opened workspace project: "+name);
    }
    /** Inspect a saved AI review envelope; never treat a file as backend authorization. */
    private void inspectAiReview() throws Exception {
        Path file=pick("Open AI proposal_review JSON (read-only)",false);
        if(file==null)return;
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>1024*1024)
            throw new IOException("Select a regular AI review JSON file smaller than 1 MiB.");
        JSONObject envelope=new JSONObject(Files.readString(file));
        JSONObject proposal=envelope.optBoolean("ok")?envelope.getJSONObject("data"):envelope;
        String id=proposal.optString("id"),project=proposal.optString("project"),
            revision=proposal.optString("revision"),fingerprint=proposal.optString("review_fingerprint");
        if(!id.matches("[0-9a-f]{32}")||project.isBlank()||revision.isBlank()||
            !fingerprint.matches("[0-9a-f]{64}")||!proposal.optString("status").equals("pending"))
            throw new IOException("Not a valid pending AI proposal_review response.");
        org.json.JSONArray diffs=proposal.getJSONArray("diffs");
        if(diffs.length()==0||diffs.length()>100)
            throw new IOException("AI proposal must include 1–100 review diffs.");
        StringBuilder text=new StringBuilder("AI PROPOSAL — REVIEW ONLY\\n");
        text.append("Source project package: ").append(project).append("\\nRevision: ").append(revision)
            .append("\\nProposal: ").append(id).append("\\nReview fingerprint: ").append(fingerprint)
            .append("\\n\\n");
        for(int i=0;i<diffs.length();i++){
            JSONObject diff=diffs.getJSONObject(i);
            text.append("FILE: ").append(diff.getString("path")).append("\\n")
                .append(diff.optString("reason")).append("\\n")
                .append(diff.getString("diff")).append("\\n\\n");
        }
        JTextArea view=new JTextArea(text.toString(),27,90);
        view.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        view.setEditable(false);view.setCaretPosition(0);
        JOptionPane.showMessageDialog(window,new JScrollPane(view),
            "AI review (no backend authorization)",JOptionPane.PLAIN_MESSAGE);
        status.setText("AI review inspected. Applying requires a trusted authenticated AI transport, "+
            "fresh backend review and explicit user approval. No changes were applied.");
    }
    private void importReviewedProposal() throws Exception {
        Path source=pick("Open proposed Studio JSON for review",false);
        if(source==null)return;
        String proposed=read(source);
        String original=editor.getText();
        String report=ModificationPlan.summarize(original,proposed);
        JTextArea details=new JTextArea(report,24,82);
        details.setEditable(false);details.setCaretPosition(0);
        int choice=JOptionPane.showConfirmDialog(window,new JScrollPane(details),
            "External proposal — review before applying",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE);
        if(choice!=JOptionPane.YES_OPTION)return;
        if(original.equals(proposed)){status.setText("Proposal matches the current project.");return;}
        checkpointEditor();editor.setText(Blueprint.read(proposed).toString(2));
        dirty=true;
        status.setText("Reviewed proposal applied to editor. Save to create a persistent revision.");
    }
    private AndroidStudioBridge requireAndroidBridge() throws IOException {
        if(androidBridge!=null)return androidBridge;
        String root=preferences.get("androidEngineRoot","");
        if(root.isBlank())throw new IOException("Configure the Android engine checkout first.");
        androidBridge=new AndroidStudioBridge(Path.of(root),preferences.get("pythonExecutable","python"));
        return androidBridge;
    }
    private AndroidStudioBridge.Events engineEvents(){
        return new AndroidStudioBridge.Events(){
            public void progress(String stage){SwingUtilities.invokeLater(()->status.setText("Android engine · "+stage));}
            public boolean cancelled(){return Thread.currentThread().isInterrupted();}
        };
    }
    private void configureAndroidEngine() throws Exception {
        JFileChooser chooser=new JFileChooser();
        chooser.setDialogTitle("Select the checkout containing engineering/apk_engine/studio_cli.py");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(chooser.showOpenDialog(window)!=JFileChooser.APPROVE_OPTION)return;
        String python=JOptionPane.showInputDialog(window,"Python executable (absolute path recommended)",
            preferences.get("pythonExecutable","python"));
        if(python==null||python.isBlank())return;
        AndroidStudioBridge next=new AndroidStudioBridge(chooser.getSelectedFile().toPath(),python);
        androidBridge=next;
        preferences.put("androidEngineRoot",chooser.getSelectedFile().getAbsolutePath());
        preferences.put("pythonExecutable",python);
        status.setText("Android Studio engine configured. No APK has been modified.");
    }
    private void acceptApkCatalog(JSONObject catalog,Path folder) throws IOException {
        String projectId=catalog.optString("projectId");
        String revisionId=catalog.optString("revisionId");
        if(!projectId.matches("apk:[0-9a-f]{64}")||!revisionId.matches("sha256:[0-9a-f]{64}")||
            !projectId.substring(4).equals(revisionId.substring(7)))
            throw new IOException("Android engine returned inconsistent project identity.");
        apkProjectFolder=folder;apkProjectId=projectId;apkRevisionId=revisionId;
        pendingApkFingerprint=null;
    }
    private void createAndroidProject() throws Exception {
        if(selectedApk==null)throw new IOException("Inspect an APK before importing into Android Studio.");
        AndroidStudioBridge bridge=requireAndroidBridge();
        Path source=selectedApk;
        inspectApk(source);
        MessageDigest digestAlgorithm=MessageDigest.getInstance("SHA-256");
        try(InputStream stream=Files.newInputStream(source)){
            byte[] buffer=new byte[32768];int read;
            while((read=stream.read(buffer))!=-1)digestAlgorithm.update(buffer,0,read);
        }
        StringBuilder digestBuilder=new StringBuilder();
        for(byte value:digestAlgorithm.digest())
            digestBuilder.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
        String digest=digestBuilder.toString();
        Path folder=Path.of(System.getProperty("user.home"),".appmechanic","apk-projects",digest);
        if(Files.exists(folder.resolve("apk-project.json"),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("An Android project already exists for this APK. Use Open Android project.");
        background("Import APK into Android project",()->{
            JSONObject result=bridge.run("create",folder,source,null,null,engineEvents());
            SwingUtilities.invokeLater(()->{
                try{acceptApkCatalog(result,folder);status.setText("Android project imported: "+apkProjectId);}
                catch(Exception error){showFailure("Android import",error);}
            });
            return "Imported immutable Android project "+result.optString("projectId");
        });
    }
    private void openAndroidProject() throws Exception {
        AndroidStudioBridge bridge=requireAndroidBridge();
        JFileChooser chooser=new JFileChooser();
        chooser.setDialogTitle("Open an Android APK project folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if(chooser.showOpenDialog(window)!=JFileChooser.APPROVE_OPTION)return;
        Path folder=chooser.getSelectedFile().toPath();
        background("Open Android project",()->{
            JSONObject result=bridge.run("catalog",folder,null,null,null,engineEvents());
            SwingUtilities.invokeLater(()->{
                try{acceptApkCatalog(result,folder);status.setText("Android project: "+apkProjectId);}
                catch(Exception error){showFailure("Open Android project",error);}
            });
            return "Opened Android project "+result.optString("projectId");
        });
    }
    private void reviewAndroidChanges() throws Exception {
        if(apkProjectFolder==null)throw new IOException("Import or open an Android APK project first.");
        AndroidStudioBridge bridge=requireAndroidBridge();
        JTextArea input=new JTextArea("""
            [
              {"type":"string","name":"app_name","before":"Old","after":"New"}
            ]
            """,15,75);
        input.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        if(JOptionPane.showConfirmDialog(window,new JScrollPane(input),
            "Propose APK changes (JSON array; review before approval)",
            JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return;
        org.json.JSONArray changes=new org.json.JSONArray(input.getText());
        if(changes.length()==0||changes.length()>100)throw new IOException("Provide 1–100 proposed changes.");
        Path folder=apkProjectFolder;
        String identity=apkProjectId,revision=apkRevisionId;
        pendingApkFingerprint=null;
        background("Review Android modification plan",()->{
            JSONObject proposal=bridge.run("select",folder,null,changes,null,engineEvents());
            return proposal.toString();
        },raw->{
            try{
                JSONObject proposal=new JSONObject(raw);
                String fingerprint=proposal.getString("fingerprint");
                JSONObject plan=proposal.getJSONObject("plan");
                if(!fingerprint.matches("[0-9a-f]{64}"))throw new IOException("Invalid plan fingerprint.");
                if(!folder.equals(apkProjectFolder)||!identity.equals(apkProjectId)||!revision.equals(apkRevisionId))
                    throw new IOException("Android project changed during plan review; approval discarded.");
                JTextArea report=new JTextArea("Project: "+identity+"\\nRevision: "+revision+
                    "\\nPlan fingerprint: "+fingerprint+"\\n\\n"+plan.toString(2),25,85);
                report.setEditable(false);report.setCaretPosition(0);
                int decision=JOptionPane.showConfirmDialog(window,new JScrollPane(report),
                    "Review exact Android plan — approve?",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE);
                if(decision!=JOptionPane.YES_OPTION){status.setText("Android proposal remains unapproved.");return;}
                pendingApkFingerprint=fingerprint;
                background("Approve reviewed Android plan",()->{
                    JSONObject approved=bridge.run("approve",folder,null,null,fingerprint,engineEvents());
                    if(!approved.optBoolean("approved")||!fingerprint.equals(approved.optString("planSha256")))
                        throw new IOException("Android engine did not confirm exact plan approval.");
                    return "Approved Android plan "+approved.optString("proposalId")+" for "+identity;
                });
            }catch(Exception error){showFailure("Review Android plan",error);}
        });
    }
    private void externalOperation(DesktopIntegration.Operation operation) throws Exception {
        if(externalAdapter==null||!externalAdapter.supports(operation))
            throw new IOException("No installed Android adapter supports "+operation+
                ". Studio build/sign and ZIP export are separate built-in operations. See ROUND5_ADAPTERS.md.");
        if(selectedApk==null)throw new IOException("Inspect and select an APK before requesting "+operation+".");
        if(workspaceName==null)throw new IOException("Save the Studio project before requesting "+operation+".");
        if(dirty)throw new IOException("Save pending Studio changes before invoking an external adapter.");
        Path output=pick("Choose a NEW output destination for "+operation,true);
        if(output==null)return;
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new IOException("Destination already exists.");
        DesktopIntegration adapter=externalAdapter;
        DesktopIntegration.Request request=new DesktopIntegration.Request(operation,selectedApk,
            Path.of(System.getProperty("user.home"),".appmechanic","projects",workspaceName),output,null);
        background(operation.toString(),()->{
            DesktopIntegration.Result result=adapter.execute(request,new DesktopIntegration.Progress(){
                public void report(String stage,int percent){
                    SwingUtilities.invokeLater(()->status.setText(stage+" ("+percent+"%)"));
                }
                public boolean cancelled(){return Thread.currentThread().isInterrupted();}
            });
            return result.description+(result.artifact==null?"":" · "+result.artifact);
        });
    }
    private void planModification() throws Exception {
        String current=editor.getText();
        Blueprint.read(current);
        JTextArea proposed=new JTextArea(current,26,90);
        proposed.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        JTabbedPane review=new JTabbedPane();
        review.addTab("Proposed Studio JSON",new JScrollPane(proposed));
        JTextArea diff=new JTextArea(20,85);diff.setEditable(false);
        review.addTab("Modification plan",new JScrollPane(diff));
        JButton calculate=new JButton("Review changes");
        JPanel panel=new JPanel(new BorderLayout(6,6));
        panel.add(review,BorderLayout.CENTER);panel.add(calculate,BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(1000,650));
        calculate.addActionListener(e->{
            try{
                diff.setText(ModificationPlan.summarize(current,proposed.getText()));
                diff.setCaretPosition(0);review.setSelectedIndex(1);
            }catch(Exception ex){showFailure("Review modification",ex);}
        });
        int response=JOptionPane.showConfirmDialog(window,panel,
            "Plan and approve Studio modifications",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
        if(response!=JOptionPane.OK_OPTION)return;
        String next=proposed.getText();
        String explanation=ModificationPlan.summarize(current,next);
        if(next.equals(current)){status.setText("No modifications to apply.");return;}
        JTextArea summary=new JTextArea(explanation,22,75);summary.setEditable(false);
        int approved=JOptionPane.showConfirmDialog(window,new JScrollPane(summary),
            "Apply reviewed modifications?",JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE);
        if(approved!=JOptionPane.YES_OPTION)return;
        checkpointEditor();editor.setText(Blueprint.read(next).toString(2));
        dirty=true;status.setText("Approved Studio modifications applied; save to persist.");
    }
    private void compareRevision() throws Exception {
        if(workspaceName==null)throw new IOException("Open a saved workspace project first");
        java.util.List<String> history=workspace.revisions(workspaceName);
        if(history.isEmpty())throw new IOException("No saved revisions to compare");
        Object selected=JOptionPane.showInputDialog(window,"Compare current editor with saved revision",
            "Revision comparison",JOptionPane.PLAIN_MESSAGE,null,history.toArray(),history.get(0));
        if(selected==null)return;
        String comparison=StudioDiff.compare(workspace.revision(workspaceName,selected.toString()),editor.getText());
        JTextArea output=new JTextArea(comparison,28,90);
        output.setEditable(false);output.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        output.setCaretPosition(0);
        JOptionPane.showMessageDialog(window,new JScrollPane(output),"Revision comparison",JOptionPane.PLAIN_MESSAGE);
    }
    private void workspaceImport() throws Exception {
        if(!discard())return;
        Path source=pick("Import portable project ZIP",false);
        if(source==null)return;
        String name=JOptionPane.showInputDialog(window,"New workspace project name");
        if(name==null)return;
        String data=workspace.importProject(source,name);
        editHistory.clear();editor.setText(Blueprint.read(data).toString(2));
        workspaceName=name;dirty=false;status.setText("Imported workspace project: "+name);
    }
    private void openRevisionComparison() throws Exception {
        if(workspaceName==null)throw new IOException("Save or open a workspace project first.");
        java.util.List<String> versions=workspace.revisions(workspaceName);
        if(versions.isEmpty())throw new IOException("No previous revisions. Save changes to create history.");
        String[] choices={"Compare with revision","Restore revision"};
        Object selection=JOptionPane.showInputDialog(window,"Review a previous project version",
            "Revision manager",JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        if(selection==null)return;
        if(selection.equals(choices[0]))compareRevision();
        else workspaceHistory();
    }
    private void workspaceExport() throws Exception {
        if(workspaceName==null)throw new IOException("Save the project to workspace first");
        if(dirty)throw new IOException("Save workspace changes before export");
        Path output=pick("Export portable project ZIP",true);
        if(output!=null){workspace.exportProject(workspaceName,output);status.setText("Exported "+output);}
    }
    private Path selectedApk;
    private JTabbedPane workspaceTabs;
    private DesktopIntegration externalAdapter;
    private AndroidStudioBridge androidBridge;
    private Path apkProjectFolder;
    private String apkProjectId;
    private String apkRevisionId;
    private String pendingApkFingerprint;
    private final JProgressBar taskProgress=new JProgressBar();
    private final JButton taskCancel=new JButton("Cancel operation");
    private SwingWorker<String,Void> activeTask;
    private final ApkResourceBrowser apkBrowser=new ApkResourceBrowser(Desktop::extractApkEntry);
    private final StudioWorkbench designer=new StudioWorkbench(json->{
        checkpointEditor();
        editor.setText(json);
        dirty=true;
        refreshDesigner();
    });
    private boolean refreshPending;
    private void refreshDesigner(){
        if(refreshPending)return;
        refreshPending=true;
        SwingUtilities.invokeLater(()->{
            refreshPending=false;
            try{designer.load(editor.getText());}
            catch(Exception invalid){/* Keep the last valid visual document while JSON is being typed. */}
        });
    }
    private final java.util.prefs.Preferences preferences=java.util.prefs.Preferences.userNodeForPackage(Desktop.class).node("workspace");
    private final JFrame window=new JFrame("AppMechanic   /   Visual projects");
    private final JTextArea editor=new JTextArea();
    private final JTextArea status=new JTextArea("Open a visual project JSON exported from AppMechanic.",3,70);
    private final JFileChooser files=new JFileChooser();
    private final JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEADING,8,10));
    private boolean dirty;
    private Path pick(String title,boolean save){
        String last=preferences.get("lastDirectory",System.getProperty("user.home"));
        if(Files.isDirectory(Path.of(last)))files.setCurrentDirectory(new File(last));
        files.setDialogTitle(title);
        files.setSelectedFile(new File(""));
        int result=save?files.showSaveDialog(window):files.showOpenDialog(window);
        if(result!=JFileChooser.APPROVE_OPTION)return null;
        Path chosen=files.getSelectedFile().toPath();
        Path parent=chosen.toAbsolutePath().getParent();
        if(parent!=null)preferences.put("lastDirectory",parent.toString());
        return chosen;
    }
    private boolean discard(){
        return !dirty||JOptionPane.showConfirmDialog(window,"Discard unsaved edits?","Project",
            JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION;
    }
    private interface Action {void run() throws Exception;}
    private void action(String title,Action work){
        JButton button=new JButton(title);
        button.addActionListener(e->{
            try{work.run();}catch(Exception error){showFailure(title,error);}
        });
        actions.add(button);
    }
    private interface BackgroundOperation {String execute() throws Exception;}
    private void background(String title,BackgroundOperation operation){
        background(title,operation,null);
    }
    private void background(String title,BackgroundOperation operation,java.util.function.Consumer<String> success){
        if(activeTask!=null&&!activeTask.isDone()){
            showFailure(title,new IOException("An operation is already running."));return;
        }
        taskProgress.setIndeterminate(true);taskProgress.setVisible(true);taskCancel.setVisible(true);
        for(Component component:actions.getComponents())component.setEnabled(false);
        status.setText(title+" in progress…");
        SwingWorker<String,Void> task=new SwingWorker<>(){
            protected String doInBackground() throws Exception {return operation.execute();}
            protected void done(){
                taskProgress.setIndeterminate(false);taskProgress.setVisible(false);taskCancel.setVisible(false);
                for(Component component:actions.getComponents())component.setEnabled(true);
                try{
                    if(isCancelled())status.setText(title+" cancelled. Check the output destination before retrying.");
                    else {
                        String result=get();
                        status.setText(result);
                        if(activeTask==this)activeTask=null;
                        if(success!=null)success.accept(result);
                    }
                }catch(Exception error){
                    Throwable cause=error instanceof java.util.concurrent.ExecutionException&&error.getCause()!=null?error.getCause():error;
                    showFailure(title,new Exception(cause.getMessage(),cause));
                }finally{if(activeTask==this)activeTask=null;}
            }
        };
        activeTask=task;task.execute();
    }
    private void sign() throws Exception {
        String data=editor.getText();status.setText(summary(data));
        Path store=pick("Select a development PKCS12 keystore",false);
        if(store==null)return;
        Path output=pick("New APK file (include .apk)",true);
        if(output==null)return;
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new IOException("Output exists. Choose a new APK filename.");
        JPasswordField field=new JPasswordField();
        if(JOptionPane.showConfirmDialog(window,field,"Keystore password · sign this APK?",
                JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION){field.setText("");return;}
        char[] password=field.getPassword();field.setText("");
        background("Build and sign APK",()->build(data,store,password,output));
    }
    private void inspectSelectedApk() throws Exception {
        Path source=pick("Select APK to inspect (read-only)",false);
        if(source==null)return;
        selectApk(source);
    }
    private void bindShortcut(int key,int modifiers,String id,Action work){
        JRootPane root=window.getRootPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key,modifiers),id);
        root.getActionMap().put(id,new AbstractAction(){
            public void actionPerformed(java.awt.event.ActionEvent event){
                try{work.run();}
                catch(Exception error){showFailure(id,error);}
            }
        });
    }
    private void showFailure(String operation,Exception error){
        String message=error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();
        String advice=message.contains("keystore")||message.contains("password")?
            "Check the PKCS12 file, key count, and password.":
            message.contains("adapter")||message.contains("Adapter")?
            "Install a compatible Android engine adapter before retrying; see ROUND5_ADAPTERS.md.":
            message.contains("revision")||message.contains("project")?
            "Review the saved project, revision history, and Studio JSON validation.":
            message.contains("APK")||message.contains("archive")?
            "Select an accessible, valid APK and verify the output destination.":
            "Check the selected input and destination; your source project was not intentionally overwritten.";
        status.setText(operation+" failed · "+message);
        JOptionPane.showMessageDialog(window,message+"\n\nNext step: "+advice,
            operation+" failed",JOptionPane.ERROR_MESSAGE);
    }
    private void open(){
        editor.setFont(new Font(Font.MONOSPACED,Font.PLAIN,15));
        editor.setMargin(new Insets(16,16,16,16));
        editor.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){dirty=true;refreshDesigner();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){dirty=true;refreshDesigner();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){dirty=true;refreshDesigner();}
        });
        status.setEditable(false);status.setLineWrap(true);status.setWrapStyleWord(true);
        status.setBackground(new Color(227,246,241));status.setMargin(new Insets(10,15,10,15));
        action("New project",this::newProject);
        action("Project explorer",this::browseWorkspace);
        action("Workspace save",this::workspaceSave);
        action("History",this::openRevisionComparison);
        action("Plan modifications",this::planModification);
        action("Review proposal file",this::importReviewedProposal);
        action("Inspect AI review",this::inspectAiReview);
        action("Configure Android engine",this::configureAndroidEngine);
        action("Import APK project",this::createAndroidProject);
        action("Open Android project",this::openAndroidProject);
        action("Review Android changes",this::reviewAndroidChanges);
        action("Import ZIP",this::workspaceImport);
        action("Export ZIP",this::workspaceExport);
        action("Undo project edit",this::undoProject);
        action("Open JSON",()->{
            if(!discard())return;
            Path source=pick("Open project",false);
            if(source==null)return;
            String raw=read(source);
            editHistory.clear();workspaceName=null;
            editor.setText(Blueprint.read(raw).toString(2));editor.setCaretPosition(0);
            dirty=false;status.setText(summary(raw));
        });
        action("Validate",()->status.setText(summary(editor.getText())));
        action("Visual preview",this::previewProject);
        action("Workspace workflow",()->{
            String[] steps={"New project","Open project","Inspect APK","Visual designer","Preview","Review modifications","Revision history","Export ZIP","Build signed APK"};
            Object selected=JOptionPane.showInputDialog(window,"Choose a workspace step",
                "AppMechanic desktop workflow",JOptionPane.PLAIN_MESSAGE,null,steps,steps[0]);
            if(selected==null)return;
            switch(selected.toString()){
                case "New project":newProject();break;
                case "Open project":workspaceOpen();break;
                case "Inspect APK":inspectSelectedApk();break;
                case "Visual designer":status.setText("Use the Visual designer tab to edit screens and properties.");break;
                case "Preview":previewProject();break;
                case "Review modifications":planModification();break;
                case "Revision history":openRevisionComparison();break;
                case "Export ZIP":workspaceExport();break;
                case "Build signed APK":sign();break;
            }
        });
        action("APK explorer",()->{
            if(selectedApk==null){inspectSelectedApk();return;}
            workspaceTabs.setSelectedComponent(apkBrowser);
            status.setText("Inspecting "+selectedApk.getFileName()+" in the read-only APK resources tab.");
        });
        action("Inspect APK",this::inspectSelectedApk);
        action("Format",()->{String formatted=Blueprint.read(editor.getText()).toString(2);if(!formatted.equals(editor.getText())){checkpointEditor();editor.setText(formatted);}});
        action("Save a copy",()->{
            String raw=editor.getText();
            Blueprint.read(raw);
            Path file=pick("New JSON file",true);
            if(file!=null){Files.writeString(file,raw,StandardOpenOption.CREATE_NEW);dirty=false;status.setText("Saved "+file);}
        });
        action("Sign and build APK",this::sign);

        JTabbedPane tabs=new JTabbedPane();
        workspaceTabs=tabs;
        tabs.addTab("Visual designer",designer);
        tabs.addTab("Studio JSON",new JScrollPane(editor));
        tabs.addTab("APK resources",apkBrowser);
        window.add(new JScrollPane(actions,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED),BorderLayout.NORTH);
        window.add(tabs,BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout(5,5));
        JPanel taskBar=new JPanel(new FlowLayout(FlowLayout.TRAILING));
        taskProgress.setPreferredSize(new Dimension(150,14));taskProgress.setVisible(false);
        taskCancel.setVisible(false);
        taskCancel.addActionListener(e->{if(activeTask!=null&&!activeTask.isDone())activeTask.cancel(true);});
        taskBar.add(taskProgress);taskBar.add(taskCancel);
        footer.add(taskBar,BorderLayout.NORTH);
        footer.add(new JScrollPane(status),BorderLayout.CENTER);
        window.add(footer,BorderLayout.SOUTH);
        refreshDesigner();
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter(){
            public void windowClosing(java.awt.event.WindowEvent e){if(discard()){
                preferences.putInt("windowWidth",window.getWidth());
                preferences.putInt("windowHeight",window.getHeight());
                window.dispose();
            }}
        });
        int menu=java.awt.event.InputEvent.CTRL_DOWN_MASK;
        bindShortcut(java.awt.event.KeyEvent.VK_N,menu,"New project",this::newProject);
        bindShortcut(java.awt.event.KeyEvent.VK_O,menu,"Open workspace",this::workspaceOpen);
        bindShortcut(java.awt.event.KeyEvent.VK_S,menu,"Save workspace",this::workspaceSave);
        bindShortcut(java.awt.event.KeyEvent.VK_Z,menu,"Undo project",this::undoProject);
        bindShortcut(java.awt.event.KeyEvent.VK_F,menu,"Project explorer",this::browseWorkspace);
        bindShortcut(java.awt.event.KeyEvent.VK_P,menu|java.awt.event.InputEvent.SHIFT_DOWN_MASK,"Preview",this::previewProject);
        int width=Math.max(880,preferences.getInt("windowWidth",1320));
        int height=Math.max(620,preferences.getInt("windowHeight",820));
        window.setSize(width,height);window.setLocationRelativeTo(null);window.setVisible(true);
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

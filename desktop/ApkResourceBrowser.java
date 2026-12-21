package com.blacklabs.appmechanic;

import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;

/** Read-only APK resource explorer. No APK content is executed. */
final class ApkResourceBrowser extends JPanel {
    interface Extractor { long extract(Path apk,String entry,Path destination) throws Exception; }
    private final Extractor extractor;
    private final DefaultTableModel model=new DefaultTableModel(new String[]{"Archive entry","Bytes","Category"},0){
        public boolean isCellEditable(int row,int col){return false;}
    };
    private final JTable table=new JTable(model);
    private final JTextField filter=new JTextField();
    private final JTextArea details=new JTextArea();
    private final JLabel caption=new JLabel("No APK selected");
    private final java.util.List<Entry> entries=new ArrayList<>();
    private Path source;
    private static final class Entry {
        final String name,category;final long bytes;
        Entry(String name,long bytes,String category){this.name=name;this.bytes=bytes;this.category=category;}
    }
    ApkResourceBrowser(Extractor extractor){
        super(new BorderLayout(8,8));this.extractor=extractor;
        setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        JButton open=new JButton("Open APK");
        JButton export=new JButton("Extract selected");
        JPanel header=new JPanel(new BorderLayout(6,6));
        JPanel commands=new JPanel(new FlowLayout(FlowLayout.LEFT));
        commands.add(open);commands.add(export);commands.add(caption);
        header.add(commands,BorderLayout.NORTH);
        header.add(filter,BorderLayout.SOUTH);
        filter.setToolTipText("Filter archive entries by name or category");
        add(header,BorderLayout.NORTH);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        details.setEditable(false);
        details.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),new JScrollPane(details));
        split.setResizeWeight(.75);
        add(split,BorderLayout.CENTER);
        open.addActionListener(e->{
            JFileChooser picker=new JFileChooser();
            picker.setDialogTitle("Open APK for read-only inspection");
            if(picker.showOpenDialog(this)==JFileChooser.APPROVE_OPTION){
                try{load(picker.getSelectedFile().toPath());}
                catch(Exception error){showError(error);}
            }
        });
        export.addActionListener(e->{
            int selected=table.getSelectedRow();
            if(source==null||selected<0)return;
            String entry=(String)model.getValueAt(table.convertRowIndexToModel(selected),0);
            JFileChooser picker=new JFileChooser();
            picker.setSelectedFile(new File(Path.of(entry).getFileName().toString()));
            if(picker.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION)return;
            try{
                long bytes=extractor.extract(source,entry,picker.getSelectedFile().toPath());
                details.setText("Extracted "+bytes+" bytes to "+picker.getSelectedFile());
            }catch(Exception error){showError(error);}
        });
        filter.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent e){refresh();}
            public void removeUpdate(DocumentEvent e){refresh();}
            public void changedUpdate(DocumentEvent e){refresh();}
        });
        table.getSelectionModel().addListSelectionListener(e->{
            if(e.getValueIsAdjusting())return;
            int row=table.getSelectedRow();
            if(row>=0){
                int index=table.convertRowIndexToModel(row);
                details.setText("Entry: "+model.getValueAt(index,0)+"\nBytes: "+model.getValueAt(index,1)
                    +"\nCategory: "+model.getValueAt(index,2)+"\nRead-only inspection; no archive code executed.");
            }
        });
    }
    private void showError(Exception error){
        JOptionPane.showMessageDialog(this,error.getMessage(),"APK browser",JOptionPane.ERROR_MESSAGE);
    }
    void load(Path apk) throws Exception {
        Desktop.inspectApk(apk);
        java.util.List<Entry> next=new ArrayList<>();
        try(ZipFile zip=new ZipFile(apk.toFile())){
            Enumeration<? extends ZipEntry> all=zip.entries();
            while(all.hasMoreElements()){
                ZipEntry entry=all.nextElement();
                if(entry.isDirectory())continue;
                String name=entry.getName();
                String category=name.startsWith("res/")?"Android resources":
                    name.equals("resources.arsc")?"Resource table":
                    name.equals("AndroidManifest.xml")?"Manifest":
                    name.endsWith(".dex")?"DEX":
                    name.startsWith("assets/")?"Assets":
                    name.startsWith("lib/")?"Native library":"Other";
                next.add(new Entry(name,entry.getSize(),category));
            }
        }
        entries.clear();entries.addAll(next);source=apk;
        caption.setText(apk.getFileName()+" · "+entries.size()+" files");
        refresh();
    }
    private void refresh(){
        model.setRowCount(0);
        String needle=filter.getText().trim().toLowerCase(Locale.ROOT);
        for(Entry e:entries)
            if(e.name.toLowerCase(Locale.ROOT).contains(needle)||e.category.toLowerCase(Locale.ROOT).contains(needle))
                model.addRow(new Object[]{e.name,e.bytes,e.category});
    }
}

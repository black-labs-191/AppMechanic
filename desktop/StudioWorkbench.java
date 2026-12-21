package com.blacklabs.appmechanic;

import java.awt.*;
import java.util.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.tree.*;
import org.json.*;

/** Three-pane Studio document editor with synchronized hierarchy and visual surface. */
final class StudioWorkbench extends JPanel {
    interface ChangeSink { void changed(String json); }
    private final ChangeSink sink;
    private final JTree hierarchy=new JTree();
    private final JPanel surface=new JPanel();
    private final JPanel properties=new JPanel(new GridBagLayout());
    private final JLabel heading=new JLabel("Studio designer");
    private final JComboBox<String> device=new JComboBox<>(new String[]{"Phone · 360 px","Tablet · 600 px"});
    private JSONObject document;
    private int selectedPage=0,selectedItem=-1;
    private boolean updating;
    private final JButton addControl=new JButton("Add control");
    StudioWorkbench(ChangeSink sink) {
        super(new BorderLayout(8,8));this.sink=sink;
        setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        JPanel toolbar=new JPanel(new BorderLayout());
        toolbar.add(heading,BorderLayout.CENTER);
        JPanel controls=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
        controls.add(addControl);controls.add(device);toolbar.add(controls,BorderLayout.EAST);
        addControl.addActionListener(e->addControl());
        add(toolbar,BorderLayout.NORTH);
        surface.setLayout(new BoxLayout(surface,BoxLayout.Y_AXIS));
        JPanel stage=new JPanel(new FlowLayout(FlowLayout.CENTER,16,16));
        stage.add(surface);
        JScrollPane visual=new JScrollPane(stage);
        JScrollPane treeScroll=new JScrollPane(hierarchy);
        treeScroll.setPreferredSize(new Dimension(240,500));
        JScrollPane propertyScroll=new JScrollPane(properties);
        propertyScroll.setPreferredSize(new Dimension(260,500));
        JSplitPane right=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,visual,propertyScroll);
        right.setResizeWeight(.72);
        JSplitPane main=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,treeScroll,right);
        main.setResizeWeight(.20);
        add(main,BorderLayout.CENTER);
        hierarchy.addTreeSelectionListener(e->{
            if(updating||document==null)return;
            DefaultMutableTreeNode node=(DefaultMutableTreeNode)hierarchy.getLastSelectedPathComponent();
            if(node==null)return;
            Object value=node.getUserObject();
            if(value instanceof Selection){
                Selection selection=(Selection)value;
                selectedPage=selection.page;selectedItem=selection.item;
                render();
            }
        });
        device.addActionListener(e->{if(document!=null)render();});
    }
    void load(String json) throws Exception {
        JSONObject validated=Blueprint.read(json);
        document=validated;
        selectedPage=Math.min(selectedPage,validated.getJSONArray("pages").length()-1);
        if(selectedItem>=validated.getJSONArray("pages").getJSONObject(selectedPage).getJSONArray("items").length())selectedItem=-1;
        rebuildTree();render();
    }
    private static final class Selection {
        final int page,item;final String title;
        Selection(int page,int item,String title){this.page=page;this.item=item;this.title=title;}
        public String toString(){return title;}
    }
    private void rebuildTree(){
        updating=true;
        try{
            DefaultMutableTreeNode root=new DefaultMutableTreeNode(document.getString("name"));
            JSONArray pages=document.getJSONArray("pages");
            for(int p=0;p<pages.length();p++){
                JSONObject page=pages.getJSONObject(p);
                DefaultMutableTreeNode screen=new DefaultMutableTreeNode(new Selection(p,-1,page.getString("title")));
                root.add(screen);
                JSONArray items=page.getJSONArray("items");
                for(int i=0;i<items.length();i++){
                    JSONObject item=items.getJSONObject(i);
                    screen.add(new DefaultMutableTreeNode(new Selection(p,i,
                        item.getString("type")+" · "+item.optString("text",""))));
                }
            }
            hierarchy.setModel(new DefaultTreeModel(root));
            for(int i=0;i<hierarchy.getRowCount();i++)hierarchy.expandRow(i);
        }finally{updating=false;}
    }
    private void render(){
        if(document==null)return;
        JSONArray pages=document.getJSONArray("pages");
        JSONObject page=pages.getJSONObject(selectedPage);
        heading.setText(document.getString("name")+"  /  "+page.getString("title"));
        surface.removeAll();
        surface.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(190,200,210)),
            BorderFactory.createEmptyBorder(20,18,20,18)));
        surface.setBackground(Color.decode(document.getString("background")));
        int width=device.getSelectedIndex()==1?600:360;
        surface.setPreferredSize(new Dimension(width,600));
        JLabel title=new JLabel(page.getString("title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD,23f));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        surface.add(title);surface.add(Box.createVerticalStrut(16));
        JSONArray items=page.getJSONArray("items");
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);
            String type=item.getString("type"),value=item.optString("text","");
            JComponent widget;
            switch(type){
                case "button":{
                    JButton b=new JButton(value);
                    b.setBackground(Color.decode(document.getString("accent")));
                    b.setForeground(Color.WHITE);widget=b;break;
                }
                case "field":widget=new JTextField(value);break;
                case "switch":case "check":widget=new JCheckBox(value);break;
                case "slider":widget=new JSlider(0,100,item.optInt("value",50));break;
                case "progress":{
                    JProgressBar b=new JProgressBar(0,100);b.setValue(item.optInt("value",50));widget=b;break;
                }
                case "divider":widget=new JSeparator();break;
                case "space":{
                    JPanel gap=new JPanel();gap.setOpaque(false);
                    gap.setPreferredSize(new Dimension(10,item.optInt("padding",16)));widget=gap;break;
                }
                default:{
                    JLabel label=new JLabel("<html>"+escape(value)+"</html>");
                    label.setFont(label.getFont().deriveFont(type.equals("heading")?Font.BOLD:Font.PLAIN,
                        (float)item.optInt("size",type.equals("heading")?24:15)));
                    if(item.has("color"))label.setForeground(Color.decode(item.getString("color")));
                    widget=label;
                }
            }
            final int index=i;
            widget.addMouseListener(new java.awt.event.MouseAdapter(){
                public void mouseClicked(java.awt.event.MouseEvent e){
                    selectedItem=index;render();
                }
            });
            widget.setAlignmentX(Component.LEFT_ALIGNMENT);
            if(i==selectedItem)widget.setBorder(BorderFactory.createLineBorder(new Color(40,125,220),2));
            surface.add(widget);surface.add(Box.createVerticalStrut(10));
        }
        surface.revalidate();surface.repaint();
        renderProperties(page);
    }
    private static String escape(String s){
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\n","<br>");
    }
    private void field(String label,String value,java.util.function.Consumer<String> apply,int row){
        GridBagConstraints c=new GridBagConstraints();
        c.gridx=0;c.gridy=row;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;
        c.insets=new Insets(5,7,3,7);
        properties.add(new JLabel(label),c);
        JTextField input=new JTextField(value);
        c.gridy=row+1;
        properties.add(input,c);
        input.addActionListener(e->apply.accept(input.getText()));
        input.addFocusListener(new java.awt.event.FocusAdapter(){
            public void focusLost(java.awt.event.FocusEvent e){
                if(!input.getText().equals(value))apply.accept(input.getText());
            }
        });
    }
    private void change(java.util.function.Consumer<JSONObject> edit){
        try{
            JSONObject next=new JSONObject(document.toString());
            edit.accept(next);
            String serialized=next.toString(2);
            Blueprint.read(serialized);
            sink.changed(serialized);
        }catch(Exception error){
            JOptionPane.showMessageDialog(this,error.getMessage(),"Invalid Studio edit",JOptionPane.ERROR_MESSAGE);
            render();
        }
    }
    private void renderProperties(JSONObject page){
        properties.removeAll();
        if(selectedItem<0){
            field("Screen title",page.getString("title"),value->change(d->
                d.getJSONArray("pages").getJSONObject(selectedPage).put("title",value)),0);
            field("Application name",document.getString("name"),value->change(d->d.put("name",value)),2);
            field("Accent color",document.getString("accent"),value->change(d->d.put("accent",value)),4);
            field("Background color",document.getString("background"),value->change(d->d.put("background",value)),6);
        }else{
            JSONObject item=page.getJSONArray("items").getJSONObject(selectedItem);
            int p=selectedPage,i=selectedItem;
            int row=0;
            for(String key:new String[]{"text","color","size","value","padding","action","target","message"}){
                if(!item.has(key))continue;
                Object old=item.get(key);
                field(key,String.valueOf(old),value->change(d->{
                    JSONObject target=d.getJSONArray("pages").getJSONObject(p).getJSONArray("items").getJSONObject(i);
                    if(old instanceof Number)target.put(key,Integer.parseInt(value));
                    else target.put(key,value);
                }),row);
                row+=2;
            }
            JButton up=new JButton("Move up"),down=new JButton("Move down"),duplicate=new JButton("Duplicate"),remove=new JButton("Remove");
            up.addActionListener(e->move(-1));down.addActionListener(e->move(1));
            duplicate.addActionListener(e->change(d->{
                JSONArray array=d.getJSONArray("pages").getJSONObject(p).getJSONArray("items");
                JSONArray copy=new JSONArray();
                for(int n=0;n<array.length();n++){copy.put(array.get(n));if(n==i)copy.put(new JSONObject(array.getJSONObject(n).toString()));}
                d.getJSONArray("pages").getJSONObject(p).put("items",copy);
            }));
            remove.addActionListener(e->change(d->d.getJSONArray("pages").getJSONObject(p).getJSONArray("items").remove(i)));
            JPanel buttons=new JPanel(new GridLayout(2,2,4,4));
            for(JButton button:new JButton[]{up,down,duplicate,remove})buttons.add(button);
            GridBagConstraints c=new GridBagConstraints();c.gridx=0;c.gridy=row;c.fill=GridBagConstraints.HORIZONTAL;
            c.weightx=1;properties.add(buttons,c);
        }
        properties.revalidate();properties.repaint();
    }
    private void addControl(){
        if(document==null)return;
        String[] types={"text","heading","button","field","switch","check","slider","progress","divider","space"};
        Object choice=JOptionPane.showInputDialog(this,"Component type","Add component",
            JOptionPane.PLAIN_MESSAGE,null,types,types[0]);
        if(choice==null)return;
        String type=choice.toString();
        String value="";
        if(!type.equals("divider")&&!type.equals("space")&&!type.equals("slider")&&!type.equals("progress")){
            value=JOptionPane.showInputDialog(this,"Visible text","New "+type);
            if(value==null)return;
        }
        final String label=value;
        final int page=selectedPage;
        change(d->{
            JSONObject item=new JSONObject().put("type",type);
            if(!type.equals("divider")&&!type.equals("space")&&!type.equals("slider")&&!type.equals("progress"))
                item.put("text",label);
            if(type.equals("button"))item.put("action","count");
            if(type.equals("slider")||type.equals("progress"))item.put("value",50);
            if(type.equals("space"))item.put("padding",16);
            d.getJSONArray("pages").getJSONObject(page).getJSONArray("items").put(item);
        });
    }
    private void move(int delta){
        int p=selectedPage,i=selectedItem;
        change(d->{
            JSONArray array=d.getJSONArray("pages").getJSONObject(p).getJSONArray("items");
            int target=i+delta;
            if(target<0||target>=array.length())throw new IllegalArgumentException("Control is at the edge");
            Object previous=array.get(target);
            array.put(target,array.get(i));array.put(i,previous);
        });
    }
}

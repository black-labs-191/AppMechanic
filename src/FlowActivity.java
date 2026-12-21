package com.blacklabs.appmechanic;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Shared native renderer. The exported app loads only its own packaged data. */
public final class FlowActivity extends Activity {
    private JSONArray pages;
    private int accent,background,current;
    private boolean preview;
    private final ArrayDeque<Integer> previous=new ArrayDeque<>();
    private final Map<String,String> state=new HashMap<>();
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int ink(int bg){return Color.luminance(bg)>.35f?Color.rgb(23,34,48):Color.WHITE;}
    private GradientDrawable shape(int color,int radius){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        try{
            preview=getPackageName().equals("com.blacklabs.appmechanic");
            String data;
            if(preview)data=getIntent().getStringExtra("project");
            else try(InputStream in=getAssets().open("project.json")){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;)bytes.write(buf,0,n);
                data=bytes.toString("UTF-8");
            }
            JSONObject p=Blueprint.read(data);
            accent=Color.parseColor(p.getString("accent"));
            background=Color.parseColor(p.getString("background"));
            pages=p.getJSONArray("pages");
            show(saved!=null?saved.getInt("page"):preview?getIntent().getIntExtra("page",0):0);
        }catch(Exception ex){Toast.makeText(this,"Cannot load visual project",Toast.LENGTH_LONG).show();finish();}
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("page",current);}
    @Override public void onBackPressed(){
        if(previous.isEmpty())finish();else show(previous.pop());
    }
    private void show(int page){
        current=page;
        JSONObject screen=pages.optJSONObject(page);
        if(screen==null){finish();return;}
        ScrollView scroller=new ScrollView(this);
        scroller.setBackgroundColor(background);
        scroller.setFitsSystemWindows(true);
        LinearLayout stack=new LinearLayout(this);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setPadding(dp(20),dp(36),dp(20),dp(36));
        scroller.addView(stack,new ScrollView.LayoutParams(-1,-2));
        if(previous.size()>0 || preview){
            Button back=new Button(this);
            back.setText(previous.isEmpty()?"Return to editor":"Back");
            back.setAllCaps(false);
            back.setOnClickListener(v->onBackPressed());
            stack.addView(back);
        }
        setTitle(screen.optString("title"));
        JSONArray items=screen.optJSONArray("items");
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            final int index=i;
            View v=widget(item,page+"."+index);
            int width=item.optInt("width",100);
            int gravity="end".equals(item.optString("align"))?Gravity.END:
                "center".equals(item.optString("align"))?Gravity.CENTER_HORIZONTAL:Gravity.START;
            String type=item.optString("type");
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,
                type.equals("space")?dp(item.optInt("padding",16)):type.equals("divider")?dp(1):-2);
            lp.gravity=gravity;
            lp.bottomMargin=dp(12);
            stack.addView(v,lp);
            if(width<100)stack.addOnLayoutChangeListener((a,l,t,r,b,ol,ot,or,ob)->{
                int target=(a.getWidth()-a.getPaddingLeft()-a.getPaddingRight())*width/100;
                if(target>0 && target!=lp.width){lp.width=target;v.setLayoutParams(lp);}
            });
            if(v instanceof TextView)((TextView)v).setGravity(gravity|Gravity.CENTER_VERTICAL);
            if(preview)v.setOnLongClickListener(view->{
                setResult(RESULT_OK,new Intent().putExtra("page",page).putExtra("item",index));
                finish();return true;
            });
        }
        setContentView(scroller);
    }
    private View widget(JSONObject item,String id){
        String kind=item.optString("type"),label=item.optString("text");
        int color=item.has("color")?Color.parseColor(item.optString("color")):accent;
        int padding=dp(item.optInt("padding",kind.equals("text")?4:14));
        if(kind.equals("space")||kind.equals("divider")){
            View v=new View(this);
            if(kind.equals("divider"))v.setBackgroundColor(color);
            return v;
        }
        if(kind.equals("slider")||kind.equals("progress")){
            ProgressBar bar=kind.equals("slider")?new SeekBar(this):new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);bar.setProgress(item.optInt("value",50));bar.setContentDescription(label);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
            return bar;
        }
        TextView v;
        if(kind.equals("button")){
            Button button=new Button(this);
            button.setAllCaps(false);
            button.setOnClickListener(view->{
                switch(item.optString("action")){
                    case "open":
                        if(previous.size()<64){previous.push(current);show(item.optInt("target"));}break;
                    case "back":onBackPressed();break;
                    case "dialog":new AlertDialog.Builder(this).setTitle(label).setMessage(item.optString("message")).setPositiveButton("OK",null).show();break;
                    case "count":
                        String value=String.valueOf(Integer.parseInt(state.containsKey(id)?state.get(id):"0")+1);
                        state.put(id,value);button.setText(label+" · "+value);break;
                }
            });
            v=button;
        }else if(kind.equals("field")){
            EditText field=new EditText(this);
            field.setHint(label);field.setHintTextColor(ink(background));field.setSingleLine(true);
            v=field;
        }else if(kind.equals("switch")||kind.equals("check")){
            CompoundButton toggle=kind.equals("switch")?new Switch(this):new CheckBox(this);
            toggle.setChecked("true".equals(state.get(id)));
            toggle.setOnCheckedChangeListener((view,checked)->state.put(id,String.valueOf(checked)));
            v=toggle;
        }else v=new TextView(this);
        boolean fill=kind.equals("card")||kind.equals("button");
        if(fill)v.setBackground(shape(color,item.optInt("radius",16)));
        if(!kind.equals("field"))v.setText(label+(kind.equals("button")&&state.containsKey(id)?" · "+state.get(id):""));
        v.setTextColor(fill?ink(color):item.has("color")?color:ink(background));
        v.setTextSize(item.optInt("size",kind.equals("heading")?30:16));
        if(kind.equals("heading"))v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(padding,padding,padding,padding);
        return v;
    }
}

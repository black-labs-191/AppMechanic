package com.blacklabs.appmechanic;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.XmlResourceParser;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.*;

/** Native preview of the checked-in Studio Card layout. Never inflates an imported resource. */
public final class CardPreview extends Activity {
    private int taps;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String greeting=getIntent().getStringExtra("greeting");
        int accent=getIntent().getIntExtra("accent",Color.BLACK);
        int id=getResources().getIdentifier("studio_card","xml",getPackageName());
        try (XmlResourceParser xml=getResources().getXml(id)) {
            LinearLayout card=(LinearLayout)getLayoutInflater().inflate(xml,null);
            ((TextView)card.getChildAt(0)).setTextColor(accent);
            ((TextView)card.getChildAt(1)).setText(greeting);
            Button button=(Button)card.getChildAt(2);
            button.setBackgroundTintList(ColorStateList.valueOf(accent));
            button.setOnClickListener(view -> button.setText("Taps "+(++taps)));
            setContentView(card);
        }
    }
}

package com.blacklabs.studiocard;
public final class CardActivity extends android.app.Activity {
    int taps;
    @Override public void onCreate(android.os.Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.card);
        android.widget.Button button = findViewById(R.id.counter);
        button.setOnClickListener(view -> button.setText("Taps " + (++taps)));
    }
}

package com.blacklabs.journal;

public final class MainActivity extends android.app.Activity {
    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        findViewById(R.id.action).setOnClickListener(v ->
            startActivity(new android.content.Intent(this, SettingsActivity.class)));
    }
}

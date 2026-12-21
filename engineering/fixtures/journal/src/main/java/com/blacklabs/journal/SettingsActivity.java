package com.blacklabs.journal;

public final class SettingsActivity extends android.app.Activity {
    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.settings);
        android.widget.Switch toggle = findViewById(R.id.reminders);
        toggle.setChecked(getPreferences(0).getBoolean("remind", false));
        toggle.setOnCheckedChangeListener((v, enabled) ->
            getPreferences(0).edit().putBoolean("remind", enabled).apply());
    }
}

package com.blacklabs.appmechanic;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import android.provider.Settings;
import java.io.IOException;
import org.json.JSONObject;

/** Ordinary Android APIs only. Build notifications are opt-in. */
final class DeviceDesk {
    static final String CHANNEL="studio.builds";
    final Context context;
    final NotificationManager notifications;
    DeviceDesk(Context context){
        this.context=context;
        notifications=context.getSystemService(NotificationManager.class);
    }
    private void ensure(){
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"Build results",NotificationManager.IMPORTANCE_DEFAULT));
    }
    boolean enabled(){
        return context.getSharedPreferences("builds",0).getBoolean("alerts",false);
    }
    boolean usable(){
        NotificationChannel channel=notifications.getNotificationChannel(CHANNEL);
        return notifications.areNotificationsEnabled() && (channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    JSONObject info() throws Exception {
        ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(mem);
        NotificationChannel channel=notifications.getNotificationChannel(CHANNEL);
        PowerManager power=context.getSystemService(PowerManager.class);
        return new JSONObject().put("model",Build.MANUFACTURER+" "+Build.MODEL)
            .put("api",Build.VERSION.SDK_INT).put("version",Build.VERSION.RELEASE).put("abi",Build.SUPPORTED_ABIS[0])
            .put("ram",mem.totalMem).put("available",mem.availMem).put("lowMemory",mem.lowMemory)
            .put("storage",context.getFilesDir().getUsableSpace()).put("cores",Runtime.getRuntime().availableProcessors())
            .put("battery",context.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            .put("powerSave",power.isPowerSaveMode()).put("enabled",enabled()).put("allowed",usable())
            .put("importance",channel==null?"Unconfigured":Integer.toString(channel.getImportance()));
    }
    void configure(boolean enabled) throws IOException {
        if(enabled){
            ensure();
            if(!usable())throw new IOException("Notifications disabled. Check the Android channel settings.");
        }
        context.getSharedPreferences("builds",0).edit().putBoolean("alerts",enabled).apply();
    }
    void settings(){
        ensure();
        context.startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,CHANNEL));
    }
    void notify(String title,String detail,boolean test) throws IOException {
        if(!test&&!enabled())return;
        ensure();
        if(!usable())throw new IOException("Allow notifications in Android settings.");
        Intent intent=new Intent(context,Main.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(context,1,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        notifications.notify(test?2:1,new Notification.Builder(context,CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(title)
            .setContentText(detail).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(tap).build());
    }
}

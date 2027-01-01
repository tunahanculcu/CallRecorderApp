package com.example.callrecorderapp;

import android.app.Notification;
import android.os.Build;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Map;

// Reads the caller's name from the ongoing call notification
public class CallNotifications extends NotificationListenerService {

    private static CallNotifications instance;

    // Checked in this order, before any other app
    private static final String[] FIRST = {"com.whatsapp", "com.whatsapp.w4b"};

    @Override
    public void onListenerConnected() { instance = this; }

    @Override
    public void onListenerDisconnected() { instance = null; }

    // Returns "Name (App)", or null if no call notification is found
    static String findCaller(Map<String, String> apps) {
        if (instance == null) return null;
        try {
            StatusBarNotification[] all = instance.getActiveNotifications();
            if (all == null) return null;
            for (String pkg : FIRST) {
                for (StatusBarNotification n : all) {
                    if (n.getPackageName().equals(pkg)) {
                        String name = callerName(n.getNotification());
                        if (name != null) return name + " (" + apps.get(pkg) + ")";
                    }
                }
            }
            for (StatusBarNotification n : all) {
                if (apps.containsKey(n.getPackageName())) {
                    String name = callerName(n.getNotification());
                    if (name != null) return name + " (" + apps.get(n.getPackageName()) + ")";
                }
            }
        } catch (SecurityException e) {
            return null;
        }
        return null;
    }

    private static String callerName(Notification n) {
        if (!Notification.CATEGORY_CALL.equals(n.category)) return null;
        if (Build.VERSION.SDK_INT >= 28) {
            Parcelable person = n.extras.getParcelable("android.callPerson");
            if (person instanceof android.app.Person) {
                CharSequence name = ((android.app.Person) person).getName();
                if (name != null) return name.toString();
            }
        }
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        return title == null || title.length() == 0 ? null : title.toString();
    }
}
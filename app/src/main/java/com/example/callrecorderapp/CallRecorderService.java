package com.example.callrecorderapp;

import android.accessibilityservice.AccessibilityService;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

public class CallRecorderService extends AccessibilityService {

    private static final String TAG = "CallRecorderService";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaRecorder recorder;
    private String lastApp = "Internet call";

    // Details of the recording in progress
    private File current;
    private long startedAt;
    private boolean currentVoip;
    private String caller;

    private final Map<String, String> apps = Map.of(
            "com.whatsapp", "WhatsApp",
            "com.whatsapp.w4b", "WhatsApp Business",
            "com.discord", "Discord",
            "org.telegram.messenger", "Telegram",
            "org.thoughtcrime.securesms", "Signal",
            "com.facebook.orca", "Messenger",
            "com.google.android.apps.tachyon", "Meet");

    private final Runnable checkCall = new Runnable() {
        @Override
        public void run() {
            int mode = ((AudioManager) getSystemService(AUDIO_SERVICE)).getMode();
            boolean phone = mode == AudioManager.MODE_IN_CALL;
            boolean voip = mode == AudioManager.MODE_IN_COMMUNICATION;

            if ((phone || voip) && recorder == null) startRecording(voip);
            else if (!phone && !voip && recorder != null) stopRecording();

            // The call notification can appear a few seconds late, so keep looking
            if (recorder != null && currentVoip && caller == null) {
                caller = CallNotifications.findCaller(apps);
            }

            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onServiceConnected() {
        handler.removeCallbacks(checkCall);
        handler.post(checkCall);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        CharSequence pkg = event.getPackageName();
        if (pkg != null && apps.containsKey(pkg.toString())) lastApp = apps.get(pkg.toString());
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(checkCall);
        stopRecording();
        super.onDestroy();
    }

    private void startRecording(boolean voip) {
        startedAt = System.currentTimeMillis();
        currentVoip = voip;
        caller = null;
        // Phone calls stay ".pending" (hidden from the app) until the number is checked
        String name = voip
                ? stamp(startedAt) + "-voip-" + lastApp + ".m4a"
                : "call_" + startedAt + ".pending";
        File file = new File(getExternalFilesDir(null), name);
        MediaRecorder r = new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setOutputFile(file.getAbsolutePath());
            r.prepare();
            r.start();
            recorder = r;
            current = file;
        } catch (Exception e) {
            Log.e(TAG, "Could not start recording", e);
            r.release();
        }
    }

    private void stopRecording() {
        if (recorder == null) return;
        try {
            recorder.stop();
        } catch (RuntimeException e) {
            Log.e(TAG, "Recording failed", e);
        } finally {
            recorder.release();
            recorder = null;
        }

        File file = current;
        if (currentVoip) {
            // caller looks like "Name (App)"
            String person = caller == null ? null : caller.substring(0, caller.lastIndexOf(" ("));
            if (person != null && Exceptions.INSTANCE.contains(this, person)) {
                file.delete();
            } else if (caller != null) {
                String safe = caller.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (safe.length() > 60) safe = safe.substring(0, 60);
                file.renameTo(new File(file.getParentFile(),
                        stamp(startedAt) + "-voip-" + safe + ".m4a"));
            }
        } else {
            // Give Android a moment to write the call log
            long start = startedAt;
            handler.postDelayed(() -> checkExcluded(file, start, 1), 2000);
        }
    }

    private void checkExcluded(File file, long start, int attempt) {
        String number = null;
        try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER},
                CallLog.Calls.DATE + " BETWEEN ? AND ?",
                new String[]{String.valueOf(start - 120000), String.valueOf(start + 5000)},
                CallLog.Calls.DATE + " DESC")) {
            if (c != null && c.moveToFirst()) number = c.getString(0);
        } catch (SecurityException e) {
            Log.e(TAG, "No call log permission", e);
        }

        if (number == null && attempt < 5) {
            handler.postDelayed(() -> checkExcluded(file, start, attempt + 1), 2000);
        } else if (number != null && Exceptions.INSTANCE.contains(this, number)) {
            file.delete();
        } else {
            file.renameTo(new File(file.getParentFile(),
                    file.getName().replace(".pending", ".m4a")));
        }
    }

    private String stamp(long time) {
        return new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date(time));
    }
}
package com.example.callrecorderapp;

import android.accessibilityservice.AccessibilityService;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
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
        String name = voip
                ? new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date())
                + "-voip-" + lastApp
                : "call_" + System.currentTimeMillis();
        File file = new File(getExternalFilesDir(null), name + ".m4a");
        MediaRecorder r = new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setOutputFile(file.getAbsolutePath());
            r.prepare();
            r.start();
            recorder = r;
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
    }
}
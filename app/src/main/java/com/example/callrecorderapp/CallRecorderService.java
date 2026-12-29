package com.example.callrecorderapp;

import android.accessibilityservice.AccessibilityService;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;

public class CallRecorderService extends AccessibilityService {

    private static final String TAG = "CallRecorderService";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaRecorder recorder;

    private final Runnable checkCall = new Runnable() {
        @Override
        public void run() {
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            boolean inCall = audio.getMode() == AudioManager.MODE_IN_CALL;

            if (inCall && recorder == null) startRecording();
            else if (!inCall && recorder != null) stopRecording();

            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onServiceConnected() {
        handler.removeCallbacks(checkCall);
        handler.post(checkCall);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(checkCall);
        stopRecording();
        super.onDestroy();
    }

    private void startRecording() {
        File file = new File(getExternalFilesDir(null),
                "call_" + System.currentTimeMillis() + ".m4a");
        MediaRecorder r = new MediaRecorder();
        try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setOutputFile(file.getAbsolutePath());
            r.prepare();
            r.start();
            recorder = r;
            Log.d(TAG, "Recording to " + file);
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
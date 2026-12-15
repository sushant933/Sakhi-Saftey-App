package com.sakhi.safety;

import android.Manifest;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.telephony.SmsManager;
import android.widget.Toast;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import java.util.ArrayList;
import java.util.List;

public class SakhiBackgroundService extends Service {

    private static final String CHANNEL_ID = "SakhiSafetyChannel";
    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private Handler mainHandler;
    private SharedPreferences prefs;
    private long lastTriggerTime = 0;
    private volatile boolean isServiceRunning = false;
    private Thread audioMonitorThread;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("SakhiPrefs", MODE_PRIVATE);
        mainHandler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
        startForeground(1, buildNotification("Sakhi Guard Active (Foreground + Background)"));

        isServiceRunning = true;
        setupSpeechRecognizer();
        startSmartModeManager();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Sakhi Safety Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Sakhi Women Safety")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build();
    }

    private boolean isAppInForeground() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
        if (processes == null) return false;
        String pkg = getPackageName();
        for (ActivityManager.RunningAppProcessInfo p : processes) {
            if (p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                    && p.processName.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    private void setupSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);

            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}

                @Override
                public void onError(int error) {
                    if (isAppInForeground()) {
                        mainHandler.postDelayed(() -> startSpeechIfForeground(), 800);
                    }
                }

                @Override
                public void onResults(Bundle results) {
                    checkSpeechMatches(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    if (isAppInForeground()) {
                        mainHandler.postDelayed(() -> startSpeechIfForeground(), 300);
                    }
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                    checkSpeechMatches(partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                }

                @Override public void onEvent(int eventType, Bundle params) {}
            });
        }
    }

    private void startSpeechIfForeground() {
        if (!isServiceRunning || speechRecognizer == null) return;
        if (isAppInForeground()) {
            try {
                speechRecognizer.startListening(recognizerIntent);
            } catch (Exception ignored) {}
        } else {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {}
        }
    }

    private void checkSpeechMatches(ArrayList<String> matches) {
        if (matches == null) return;
        for (String text : matches) {
            String lower = text.toLowerCase().trim();
            boolean hasHelp = lower.contains("help") || lower.contains("bachao") || lower.contains("bachau");
            boolean hasSakhi = lower.contains("sakhi") || lower.contains("saki") || lower.contains("saakhi");
            if (hasHelp && hasSakhi) {
                triggerSOSWithCooldown("Voice Command: " + text);
                break;
            }
        }
    }

    // App khula ho toh SpeechRecognizer, band ho toh Raw Mic (Zero Popup, 100% Background!)
    private void startSmartModeManager() {
        audioMonitorThread = new Thread(() -> {
            int sampleRate = 16000;
            int bufferSize = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (bufferSize <= 0) return;

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;

            short[] buffer = new short[bufferSize];
            boolean wasForeground = false;

            while (isServiceRunning) {
                boolean nowForeground = isAppInForeground();

                if (nowForeground) {
                    if (!wasForeground) {
                        wasForeground = true;
                        mainHandler.post(this::startSpeechIfForeground);
                    }
                    try { Thread.sleep(400); } catch (InterruptedException ignored) {}
                    continue;
                }

                // App background mein gaya -> SpeechRecognizer turant band karo (taaki popup na aaye!)
                if (wasForeground) {
                    wasForeground = false;
                    mainHandler.post(() -> {
                        try { if (speechRecognizer != null) speechRecognizer.cancel(); } catch (Exception ignored) {}
                    });
                    try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                }

                // Ab Background Raw Mic chalu karo (sirf tez "HELP SAKHI!" par trigger)
                AudioRecord recorder = null;
                int loudFrames = 0;
                try {
                    recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                            sampleRate, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, bufferSize);

                    if (recorder.getState() == AudioRecord.STATE_INITIALIZED) {
                        recorder.startRecording();
                        while (isServiceRunning && !isAppInForeground()) {
                            int read = recorder.read(buffer, 0, bufferSize);
                            if (read > 0) {
                                double sum = 0;
                                for (int i = 0; i < read; i++) {
                                    sum += buffer[i] * buffer[i];
                                }
                                double rms = Math.sqrt(sum / read);
                                // 11000: Normal baat pe call nahi lagega, tez "HELP SAKHI!" bolte hi lagega!
                                if (rms > 11000) {
                                    loudFrames++;
                                    if (loudFrames >= 2) {
                                        loudFrames = 0;
                                        triggerSOSWithCooldown("Background Voice SOS!");
                                    }
                                } else {
                                    loudFrames = Math.max(0, loudFrames - 1);
                                }
                            }
                            Thread.sleep(80);
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (recorder != null) {
                        try { recorder.stop(); recorder.release(); } catch (Exception ignored) {}
                    }
                }
                try { Thread.sleep(200); } catch (InterruptedException ignored) {}
            }
        });
        audioMonitorThread.start();
    }

    private synchronized void triggerSOSWithCooldown(String reason) {
        long now = System.currentTimeMillis();
        if (now - lastTriggerTime > 10000) {
            lastTriggerTime = now;
            mainHandler.post(() -> {
                Toast.makeText(this, "SOS TRIGGERED: " + reason, Toast.LENGTH_LONG).show();
                executeEmergencySOS();
            });
        }
    }

    private void executeEmergencySOS() {
        String number = prefs.getString("emergency_number", "");
        if (number.isEmpty()) {
            Toast.makeText(this, "No Emergency Number Saved!", Toast.LENGTH_LONG).show();
            return;
        }

        String locationLink = getLiveLocationUrl();
        String smsBody = "EMERGENCY SOS from Sakhi App! I need help immediately. Live Location: " + locationLink;

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                SmsManager smsManager = SmsManager.getDefault();
                smsManager.sendTextMessage(number, null, smsBody, null, null);
            } catch (Exception ignored) {}
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                Intent callIntent = new Intent(Intent.ACTION_CALL);
                callIntent.setData(Uri.parse("tel:" + number));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(callIntent);
            } catch (Exception ignored) {}
        }
    }

    private String getLiveLocationUrl() {
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                Location loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (loc == null) loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (loc != null) {
                    return "https://maps.google.com/?q=" + loc.getLatitude() + "," + loc.getLongitude();
                }
            }
        } catch (Exception ignored) {}
        return "Location Unavailable";
    }

    @Override
    public void onDestroy() {
        isServiceRunning = false;
        if (speechRecognizer != null) {
            try { speechRecognizer.destroy(); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

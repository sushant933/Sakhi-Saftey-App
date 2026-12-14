package com.sakhi.safety;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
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

public class SakhiBackgroundService extends Service {

    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private float lastPeakRms = 0f;
    private long lastTriggerTime = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("SakhiPrefs", MODE_PRIVATE);
        createNotificationChannel();
        Notification notification = new NotificationCompat.Builder(this, "SAKHI_CHANNEL")
                .setContentTitle("Sakhi Protection Active")
                .setContentText("Listening for 'Help Sakhi' or 'Bachao Sakhi'...")
                .setSmallIcon(R.drawable.ic_launcher)
                .setOngoing(true)
                .build();
        startForeground(1, notification);
        initSpeechRecognizer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "TRIGGER_SOS_NOW".equals(intent.getAction())) {
            executeEmergencySOS();
        } else {
            startListeningLoop();
        }
        return START_STICKY;
    }

    private void initSpeechRecognizer() {
        mainHandler.post(() -> {
            if (speechRecognizer != null) {
                speechRecognizer.destroy();
            }
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);

            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) { lastPeakRms = 0f; }

                @Override
                public void onBeginningOfSpeech() {}

                @Override
                public void onRmsChanged(float rmsdB) {
                    if (rmsdB > lastPeakRms) lastPeakRms = rmsdB;
                }

                @Override
                public void onBufferReceived(byte[] buffer) {}

                @Override
                public void onEndOfSpeech() {}

                @Override
                public void onError(int error) {
                    restartListeningDelayed(300);
                }

                @Override
                public void onResults(Bundle results) {
                    checkSpeechMatches(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    restartListeningDelayed(200);
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                    checkSpeechMatches(partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                }

                @Override
                public void onEvent(int eventType, Bundle params) {}
            });
            startListeningLoop();
        });
    }

    private void startListeningLoop() {
        mainHandler.post(() -> {
            try {
                if (speechRecognizer != null) {
                    speechRecognizer.startListening(recognizerIntent);
                }
            } catch (Exception e) {
                restartListeningDelayed(500);
            }
        });
    }

    private void restartListeningDelayed(long delayMs) {
        mainHandler.postDelayed(this::startListeningLoop, delayMs);
    }

    private void checkSpeechMatches(ArrayList<String> matches) {
        if (matches == null) return;
        for (String text : matches) {
            String lower = text.toLowerCase().trim();
            if (lower.contains("help sakhi") || lower.contains("help saki") ||
                lower.contains("bachao sakhi") || lower.contains("bachau sakhi") ||
                lower.contains("bachao saki") || lower.contains("bachau saki")) {

                if (isOwnerVoiceMatched()) {
                    long now = System.currentTimeMillis();
                    if (now - lastTriggerTime > 10000) {
                        lastTriggerTime = now;
                        executeEmergencySOS();
                    }
                } else {
                    mainHandler.post(() -> Toast.makeText(this, "Voice mismatch! Ignored.", Toast.LENGTH_SHORT).show());
                }
                break;
            }
        }
    }

private boolean isOwnerVoiceMatched() {
        boolean isRegistered = prefs.getBoolean("voice_registered", false);
        if (!isRegistered) return true;
        float savedRms = prefs.getFloat("owner_rms", 0.15f);
        float normalizedCurrent = Math.max(0.05f, Math.min(1.0f, (lastPeakRms + 2.0f) / 12.0f));
        float diff = Math.abs(savedRms - normalizedCurrent);
        return diff <= 0.65f;
    }

    private void executeEmergencySOS() {
        String number = prefs.getString("emergency_number", "");
        if (number.isEmpty()) {
            mainHandler.post(() -> Toast.makeText(this, "No Emergency Number Saved!", Toast.LENGTH_LONG).show());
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
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                Location loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (loc == null) loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (loc != null) {
                    return "https://maps.google.com/?q=" + loc.getLatitude() + "," + loc.getLongitude();
                }
            }
        } catch (Exception ignored) {}
        return "GPS Location Unavailable (Check GPS)";
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("SAKHI_CHANNEL", "Sakhi Safety Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        if (speechRecognizer != null) speechRecognizer.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

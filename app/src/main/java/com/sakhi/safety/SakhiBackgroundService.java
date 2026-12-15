package com.sakhi.safety;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import java.util.ArrayList;

public class SakhiBackgroundService extends Service {

    private static final String CHANNEL_ID = "SakhiSafetyChannel";
    private SpeechRecognizer speechRecognizer;
    private Handler mainHandler;
    private long lastTriggerTime = 0;
    private boolean isServiceRunning = false;

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
        startForeground(1, buildNotification("Sakhi Guard ON: Say 'Help Sakhi'"));

        isServiceRunning = true;
        startFreshListening();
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

    private void startFreshListening() {
        if (!isServiceRunning) return;
        mainHandler.post(() -> {
            try {
                if (speechRecognizer != null) {
                    speechRecognizer.cancel();
                    speechRecognizer.destroy();
                    speechRecognizer = null;
                }
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(getApplicationContext());
                Intent recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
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
                        scheduleNextListen(700);
                    }

                    @Override
                    public void onResults(Bundle results) {
                        checkWords(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                        scheduleNextListen(400);
                    }

                    @Override
                    public void onPartialResults(Bundle partialResults) {
                        checkWords(partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    }

                    @Override public void onEvent(int eventType, Bundle params) {}
                });

                speechRecognizer.startListening(recognizerIntent);
            } catch (Exception e) {
                scheduleNextListen(1200);
            }
        });
    }

    private void scheduleNextListen(long delayMs) {
        if (!isServiceRunning) return;
        mainHandler.removeCallbacksAndMessages(null);
        mainHandler.postDelayed(this::startFreshListening, delayMs);
    }

    private void checkWords(ArrayList<String> matches) {
        if (matches == null || matches.isEmpty()) return;
        String heard = matches.get(0);
        Toast.makeText(this, "Heard: " + heard, Toast.LENGTH_SHORT).show();

        for (String text : matches) {
            String lower = text.toLowerCase().trim();
            if (lower.contains("help") || lower.contains("sakhi") || lower.contains("saki")
                    || lower.contains("bachao") || lower.contains("bachau") || lower.contains("save")) {
                long now = System.currentTimeMillis();
                if (now - lastTriggerTime > 6000) {
                    lastTriggerTime = now;
                    mainHandler.post(() -> {
                        Intent broadcast = new Intent("SAKHI_VOICE_SOS");
                        broadcast.setPackage(getPackageName());
                        sendBroadcast(broadcast);
                    });
                    scheduleNextListen(8000);
                }
                break;
            }
        }
    }

    @Override
    public void onDestroy() {
        isServiceRunning = false;
        mainHandler.removeCallbacksAndMessages(null);
        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
                speechRecognizer.destroy();
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

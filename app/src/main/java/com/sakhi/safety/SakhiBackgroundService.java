package com.sakhi.safety;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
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

public class SakhiBackgroundService extends Service implements SensorEventListener {

    private static final String CHANNEL_ID = "SakhiSafetyChannel";
    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private Handler mainHandler;
    private SharedPreferences prefs;
    private long lastTriggerTime = 0;
    private volatile boolean isServiceRunning = false;
    private volatile boolean isSpeechActive = false;

    private Thread audioMonitorThread;
    private SensorManager sensorManager;
    private Sensor accelerometer;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("SakhiPrefs", MODE_PRIVATE);
        mainHandler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
        startForeground(1, buildNotification("Sakhi Guard Active (Help Sakhi + Drop SOS)"));

        isServiceRunning = true;
        setupDropDetection();
        setupSpeechRecognizer();
        startListeningLoop();
        startBackgroundAudioMonitor();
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

    private void setupSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);

            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) { isSpeechActive = true; }
                @Override public void onBeginningOfSpeech() { isSpeechActive = true; }
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() { isSpeechActive = false; }

                @Override
                public void onError(int error) {
                    isSpeechActive = false;
                    restartListeningDelayed(3000);
                }

                @Override
                public void onResults(Bundle results) {
                    isSpeechActive = false;
                    checkSpeechMatches(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    restartListeningDelayed(600);
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                    checkSpeechMatches(partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                }

                @Override public void onEvent(int eventType, Bundle params) {}
            });
        }
    }

    private void startListeningLoop() {
        if (!isServiceRunning || speechRecognizer == null) return;
        try {
            isSpeechActive = true;
            speechRecognizer.startListening(recognizerIntent);
        } catch (Exception e) {
            isSpeechActive = false;
            restartListeningDelayed(3000);
        }
    }

    private void restartListeningDelayed(long delayMs) {
        if (!isServiceRunning) return;
        mainHandler.removeCallbacksAndMessages(null);
        mainHandler.postDelayed(this::startListeningLoop, delayMs);
    }

    // Sirf "Help Sakhi" ya "Bachao Sakhi" bolne par hi trigger hoga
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

    // Raw Mic sirf tabhi khulega jab SpeechRecognizer band hoga -> Zero Mic Clash!
    private void startBackgroundAudioMonitor() {
        audioMonitorThread = new Thread(() -> {
            int sampleRate = 16000;
            int bufferSize = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (bufferSize <= 0) return;

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;

            short[] buffer = new short[bufferSize];
            int loudFrames = 0;

            while (isServiceRunning) {
                if (isSpeechActive) {
                    loudFrames = 0;
                    try { Thread.sleep(250); } catch (InterruptedException ignored) {}
                    continue;
                }

                AudioRecord recorder = null;
                try {
                    recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                            sampleRate, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                    if (recorder.getState() == AudioRecord.STATE_INITIALIZED) {
                        recorder.startRecording();
                        while (isServiceRunning && !isSpeechActive) {
                            int read = recorder.read(buffer, 0, bufferSize);
                            if (read > 0) {
                                double sum = 0;
                                for (int i = 0; i < read; i++) {
                                    sum += buffer[i] * buffer[i];
                                }
                                double rms = Math.sqrt(sum / read);
                                if (rms > 4500) {
                                    loudFrames++;
                                    if (loudFrames >= 2) {
                                        loudFrames = 0;
                                        triggerSOSWithCooldown("Background Shout Detected!");
                                    }
                                } else {
                                    loudFrames = Math.max(0, loudFrames - 1);
                                }
                            }
                            Thread.sleep(100);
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

    private void setupDropDetection() {
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelerometer != null) {
                sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_NORMAL);
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float x = event.values[0];
            float y = event.values[1];
            float z = event.values[2];
            double totalForce = Math.sqrt(x * x + y * y + z * z);
            if (totalForce > 25.0) {
                triggerSOSWithCooldown("Sudden Phone Drop / Impact Detected!");
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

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
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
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
        if (sensorManager != null) sensorManager.unregisterListener(this);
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

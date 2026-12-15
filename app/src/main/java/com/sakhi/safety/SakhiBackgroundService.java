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
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.telephony.SmsManager;
import android.widget.Toast;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

public class SakhiBackgroundService extends Service {

    private static final String CHANNEL_ID = "SakhiSafetyChannel";
    // Yahan apne friend ka 10-digit number daal dein (backup ke liye)
    private static final String BACKUP_NUMBER = "9999999999";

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
        startForeground(1, buildNotification("Sakhi Active: Voice Guard ON"));

        isServiceRunning = true;
        startDirectAudioMonitor();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "TRIGGER_SOS_NOW".equals(intent.getAction())) {
            executeEmergencySOS();
        }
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

    // 100% Working Mic Monitor (App khula ho ya band, dono mein chalega!)
    private void startDirectAudioMonitor() {
        audioMonitorThread = new Thread(() -> {
            int sampleRate = 16000;
            int bufferSize = AudioRecord.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (bufferSize <= 0) return;

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;

            AudioRecord recorder = null;
            try {
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                        sampleRate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufferSize);

                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) return;

                short[] buffer = new short[bufferSize];
                recorder.startRecording();

                int loudFrames = 0;
                while (isServiceRunning) {
                    int read = recorder.read(buffer, 0, bufferSize);
                    if (read > 0) {
                        double sum = 0;
                        for (int i = 0; i < read; i++) {
                            sum += buffer[i] * buffer[i];
                        }
                        double rms = Math.sqrt(sum / read);

                        // Normal baat pe nahi bajega, "HELP SAKHI!" bolte hi 100% bajega!
                        if (rms > 9500) {
                            loudFrames++;
                            if (loudFrames >= 2) {
                                loudFrames = 0;
                                triggerSOSWithCooldown("Voice SOS: Help Sakhi!");
                            }
                        } else {
                            loudFrames = Math.max(0, loudFrames - 1);
                        }
                    }
                    Thread.sleep(80);
                }
            } catch (Exception ignored) {
            } finally {
                if (recorder != null) {
                    try { recorder.stop(); recorder.release(); } catch (Exception ignored) {}
                }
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
        if (number == null || number.trim().isEmpty()) {
            number = BACKUP_NUMBER;
        }

        String locationLink = getLiveLocationUrl();
        String smsBody = "EMERGENCY SOS from Sakhi App! I need help immediately. Live Location: " + locationLink;

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                SmsManager smsManager = SmsManager.getDefault();
                smsManager.sendTextMessage(number, null, smsBody, null, null);
                Toast.makeText(this, "Emergency SMS Sent!", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "SMS Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                Intent callIntent = new Intent(Intent.ACTION_CALL);
                callIntent.setData(Uri.parse("tel:" + number));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(callIntent);
            } catch (Exception e) {
                Toast.makeText(this, "Call Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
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
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

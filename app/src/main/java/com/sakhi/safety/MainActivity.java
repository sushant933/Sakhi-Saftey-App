package com.sakhi.safety;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private EditText etPhone;
    private TextView tvStatus, tvVoiceStatus;
    private SharedPreferences prefs;
    private boolean isServiceRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("SakhiPrefs", MODE_PRIVATE);
        etPhone = findViewById(R.id.etPhone);
        tvStatus = findViewById(R.id.tvStatus);
        tvVoiceStatus = findViewById(R.id.tvVoiceStatus);

        Button btnSaveNumber = findViewById(R.id.btnSaveNumber);
        Button btnRegisterVoice = findViewById(R.id.btnRegisterVoice);
        Button btnToggleService = findViewById(R.id.btnToggleService);
        Button btnSosNow = findViewById(R.id.btnSosNow);

        etPhone.setText(prefs.getString("emergency_number", ""));
        updateVoiceStatusText();
        requestAllPermissions();

        btnSaveNumber.setOnClickListener(v -> {
            String num = etPhone.getText().toString().trim();
            if (num.isEmpty()) {
                Toast.makeText(this, "Please enter a valid number", Toast.LENGTH_SHORT).show();
            } else {
                prefs.edit().putString("emergency_number", num).apply();
                Toast.makeText(this, "Emergency Number Saved!", Toast.LENGTH_SHORT).show();
            }
        });

        btnRegisterVoice.setOnClickListener(v -> recordOwnerVoiceprint());

        btnToggleService.setOnClickListener(v -> {
            Intent serviceIntent = new Intent(this, SakhiBackgroundService.class);
            if (!isServiceRunning) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
                isServiceRunning = true;
                btnToggleService.setText("STOP BACKGROUND PROTECTION");
                tvStatus.setText("Protection Status: ACTIVE (Listening in Background)");
                tvStatus.setTextColor(0xFF4CAF50);
            } else {
                stopService(serviceIntent);
                isServiceRunning = false;
                btnToggleService.setText("START BACKGROUND PROTECTION");
                tvStatus.setText("Protection Status: OFF");
                tvStatus.setTextColor(0xFFA0A0B8);
            }
        });

        btnSosNow.setOnClickListener(v -> {
            Intent sosIntent = new Intent(this, SakhiBackgroundService.class);
            sosIntent.setAction("TRIGGER_SOS_NOW");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(sosIntent);
            } else {
                startService(sosIntent);
            }
        });
    }

    private void recordOwnerVoiceprint() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestAllPermissions();
            return;
        }
        tvVoiceStatus.setText("Listening... Speak 'Help Sakhi' clearly for 3 seconds!");
        new Thread(() -> {
            try {
                int sampleRate = 16000;
                int bufferSize = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                short[] buffer = new short[sampleRate * 3];
                recorder.startRecording();
                int read = recorder.read(buffer, 0, buffer.length);
                recorder.stop();
                recorder.release();

                double zcrSum = 0;
                double rmsSum = 0;
                int voicedFrames = 0;
                int frameSize = 512;

                for (int i = 0; i + frameSize < read; i += frameSize) {
                    double energy = 0;
                    int zeroCrossings = 0;
                    for (int j = 0; j < frameSize; j++) {
                        double val = buffer[i + j] / 32768.0;
                        energy += val * val;
                        if (j > 0 && ((buffer[i + j] >= 0 && buffer[i + j - 1] < 0) || (buffer[i + j] < 0 && buffer[i + j - 1] >= 0))) {
                            zeroCrossings++;
                        }
                    }
                    double rms = Math.sqrt(energy / frameSize);
                    if (rms > 0.02) {
                        rmsSum += rms;
                        zcrSum += (double) zeroCrossings / frameSize;
                        voicedFrames++;
                    }
                }

                float avgZcr = voicedFrames > 0 ? (float) (zcrSum / voicedFrames) : 0.1f;
                float avgRms = voicedFrames > 0 ? (float) (rmsSum / voicedFrames) : 0.05f;

                prefs.edit()
                        .putBoolean("voice_registered", true)
                        .putFloat("owner_zcr", avgZcr)
                        .putFloat("owner_rms", avgRms)
                        .apply();

                new Handler(Looper.getMainLooper()).post(() -> {
                    updateVoiceStatusText();
                    Toast.makeText(this, "Owner Voiceprint Locked Successfully!", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                new Handler(Looper.getMainLooper()).post(() ->
                        Toast.makeText(this, "Mic busy, stop background service first & retry.", Toast.LENGTH_SHORT).show()
                );
            }
        }).start();
    }

    private void updateVoiceStatusText() {
        if (prefs.getBoolean("voice_registered", false)) {
            tvVoiceStatus.setText("Voice Lock: REGISTERED (Only Owner Voice Triggers SOS)");
        } else {
            tvVoiceStatus.setText("Voice Lock: Not Registered (Tap above to lock your voice)");
        }
    }

    private void requestAllPermissions() {
        String[] permissions = {
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.SEND_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS
        };
        ActivityCompat.requestPermissions(this, permissions, 101);
    }
}

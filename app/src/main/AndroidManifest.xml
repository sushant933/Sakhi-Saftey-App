package com.sakhi.safety;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

public class MainActivity extends AppCompatActivity {

    private EditText etPhone;
    private TextView tvStatus, tvVoiceStatus;
    private SharedPreferences prefs;
    private boolean isServiceRunning = false;

    private final BroadcastReceiver voiceSosReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            triggerDirectSOS();
        }
    };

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
        tvVoiceStatus.setText("Voice Command Ready: 'Help Sakhi' / 'Bachao Sakhi'");
        requestAllPermissions();

        IntentFilter filter = new IntentFilter("SAKHI_VOICE_SOS");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(voiceSosReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(voiceSosReceiver, filter);
        }

        btnSaveNumber.setOnClickListener(v -> {
            String num = etPhone.getText().toString().trim();
            if (num.isEmpty()) {
                Toast.makeText(this, "Please enter a valid number", Toast.LENGTH_SHORT).show();
            } else {
                prefs.edit().putString("emergency_number", num).apply();
                Toast.makeText(this, "Emergency Number Saved!", Toast.LENGTH_SHORT).show();
            }
        });

        btnRegisterVoice.setOnClickListener(v -> {
            prefs.edit().putBoolean("voice_registered", true).apply();
            tvVoiceStatus.setText("Voice Lock: ACTIVE ('Help Sakhi')");
            Toast.makeText(this, "Voice Command Activated!", Toast.LENGTH_SHORT).show();
        });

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
                tvStatus.setText("Protection Status: ACTIVE");
                tvStatus.setTextColor(0xFF4CAF50);
            } else {
                stopService(serviceIntent);
                isServiceRunning = false;
                btnToggleService.setText("START BACKGROUND PROTECTION");
                tvStatus.setText("Protection Status: OFF");
                tvStatus.setTextColor(0xFFA0A0B8);
            }
        });

        btnSosNow.setOnClickListener(v -> triggerDirectSOS());
    }

    private void triggerDirectSOS() {
        String number = prefs.getString("emergency_number", "");
        if (number.isEmpty()) {
            Toast.makeText(this, "Pehle Emergency Number Save karein!", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "SOS Triggered! Calling " + number, Toast.LENGTH_SHORT).show();

        String locationLink = "Location Unavailable";
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                Location loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (loc == null) loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (loc != null) {
                    locationLink = "https://maps.google.com/?q=" + loc.getLatitude() + "," + loc.getLongitude();
                }
            }
        } catch (Exception ignored) {}

        String smsBody = "EMERGENCY SOS from Sakhi App! I need help immediately. Live Location: " + locationLink;

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                SmsManager.getDefault().sendTextMessage(number, null, smsBody, null, null);
            } catch (Exception ignored) {}
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                Intent callIntent = new Intent(Intent.ACTION_CALL);
                callIntent.setData(Uri.parse("tel:" + number));
                startActivity(callIntent);
            } catch (Exception ignored) {}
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

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(voiceSosReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}

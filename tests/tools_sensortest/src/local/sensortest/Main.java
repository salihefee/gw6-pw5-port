// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package local.sensortest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.TextView;
import java.util.*;
public class Main extends Activity implements SensorEventListener {
    static final String TAG = "SENSORTEST";
    static final int[] T = {Sensor.TYPE_HEART_RATE, Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_LIGHT,
            Sensor.TYPE_PRESSURE, Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT};
    static final String[] N = {"Heart", "Steps", "Light", "hPa", "On wrist"};
    final String[] v = {"...", "...", "...", "...", "..."};
    final int[] n = new int[5];
    final long[] last = new long[5];
    TextView t;
    SensorManager sm;
    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(18);
        t.setTextColor(0xffffffff);
        t.setBackgroundColor(0xff000000);
        setContentView(t);
        sm = getSystemService(SensorManager.class);
        List<String> miss = new ArrayList<>();
        for (String p : new String[] {"android.permission.BODY_SENSORS",
                     "android.permission.health.READ_HEART_RATE",
                     "android.permission.ACTIVITY_RECOGNITION"}) {
            boolean ok = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
            Log.i(TAG, p + " granted=" + ok);
            if (!ok)
                miss.add(p);
        }
        if (!miss.isEmpty())
            requestPermissions(miss.toArray(new String[0]), 1);
        show();
    }
    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        sm.unregisterListener(this);
        start();
    }
    void start() {
        for (int i = 0; i < T.length; i++) {
            Sensor s = sm.getDefaultSensor(T[i]);
            if (s == null) {
                v[i] = "none";
                Log.i(TAG, N[i] + " no sensor");
                continue;
            }
            boolean ok = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL, 0);
            if (!ok)
                v[i] = "refused";
            Log.i(TAG, N[i] + " sensor=" + s.getName() + " registered=" + ok);
        }
        show();
    }
    @Override
    protected void onResume() {
        super.onResume();
        start();
    }
    @Override
    protected void onPause() {
        sm.unregisterListener(this);
        super.onPause();
    }
    @Override
    public void onSensorChanged(SensorEvent e) {
        for (int i = 0; i < T.length; i++)
            if (e.sensor.getType() == T[i]) {
                n[i]++;
                v[i] = String.format(Locale.US, "%.0f", e.values[0])
                        + (i == 0 ? " (acc " + e.accuracy + ")" : "");
                long now = SystemClock.elapsedRealtime();
                if (now - last[i] >= 1000) {
                    last[i] = now;
                    Log.i(TAG, N[i] + "=" + e.values[0] + " accuracy=" + e.accuracy + " n=" + n[i]);
                    show();
                }
            }
    }
    @Override
    public void onAccuracyChanged(Sensor s, int a) {
        Log.i(TAG, s.getName() + " accuracy now " + a);
    }
    void show() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 5; i++)
            s.append(N[i]).append(": ").append(v[i]).append(i < 4 ? "\n" : "");
        t.setText(s);
    }
}

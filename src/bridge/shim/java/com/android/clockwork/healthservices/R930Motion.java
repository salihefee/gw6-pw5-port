// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemProperties;
import android.util.Log;
import com.android.internal.os.BackgroundThread;

/**
 * R930: reads the accelerometer for R930Move, only while R930Day wants it (heart rate near the
 * range where movement decides). The sensor's buffer holds 300 values (15 s) and does not wake the
 * processor; values lost while the watch sleeps are counted in the log. No wake lock. Off switch:
 * setprop debug.r930.motion 0, then steps decide as in version 6.
 */
final class R930Motion implements SensorEventListener {
    static final int STEP_US = 50000, LATENCY_US = 10000000;
    static final long GAP = 500000000L, REPORT = 1800000000000L;
    static final float ONE = 8192f / 9.80665f;
    static final R930Motion live = new R930Motion();
    private final R930Move move = new R930Move();
    private SensorManager manager;
    private volatile boolean on;
    volatile boolean asked;
    private long next, last, since, taken, lost;

    static boolean allowed() {
        return !"0".equals(SystemProperties.get("debug.r930.motion", ""));
    }

    /** On the background thread. */
    void set(boolean want) {
        if (want == asked)
            return;
        asked = want;
        want &= allowed();
        if (want == on)
            return;
        if (!want) {
            on = false;
            manager.unregisterListener(this);
            R930Day.live.sensing(false);
            R930Energy.live.sensing(false);
            report("off");
            return;
        }
        if (manager == null)
            manager = R930Spo2.sService.mContext.getSystemService(SensorManager.class);
        Sensor s = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        move.reset();
        next = last = since = taken = lost = 0;
        on = s != null
                && manager.registerListener(
                        this, s, STEP_US, LATENCY_US, BackgroundThread.getHandler());
        R930Day.live.sensing(on);
        R930Energy.live.sensing(on);
        Log.i(R930Spo2.TAG, "motion " + (on ? "on" : "not available"));
    }

    private void report(String s) {
        Log.i(R930Spo2.TAG,
                "motion " + s + ", " + taken + " values, " + lost / 1000000000L + " s lost");
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        try {
            long t = e.timestamp;
            if (!on || t <= last)
                return;
            if (last > 0 && t - last > GAP) {
                lost += t - last;
                move.gap();
                next = 0;
            }
            last = t;
            if (since == 0)
                since = t;
            if (t < next - STEP_US * 200L)
                return; // another listener made the sensor faster
            next = Math.max(next + STEP_US * 1000L, t + STEP_US * 500L);
            taken++;
            int x = Math.round(e.values[0] * ONE), y = Math.round(e.values[1] * ONE),
                z = Math.round(e.values[2] * ONE), s = move.push(x, y, z);
            R930Energy.live.moved(t / 1000000, x, y, z);
            if (s != R930Move.NONE) {
                R930Day.live.motion(t / 1000000, s);
                R930Spo2.later(R930Spo2.DAY);
            }
            if (t - since > REPORT) {
                report("on");
                since = t;
            }
        } catch (Throwable x) {
            Log.e(R930Spo2.TAG, "motion", x);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {}
}

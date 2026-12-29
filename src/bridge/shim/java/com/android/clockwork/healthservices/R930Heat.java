// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.os.Handler;
import android.os.IBinder;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.Temperature;
import android.util.Log;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;

/**
 * R930: Samsung's heat limit for this watch (SSRM: siop_s5e5515.xml "400:430", ssrm.jar
 * MainController and TempBaseLimiter), which Pixel's system does not have. From 43.0 degrees at the
 * processor's sensor on: processor at most 1.0 GHz, graphics 267 MHz. Below 40.0: full speed again.
 * Every 10 s, not in the first 5 minutes. Samsung also looks every 30 s while the battery is cool.
 * Here nothing runs then: the battery report starts the looking at 36.5, and Samsung's own log
 * never has the processor more than 2.1 above the battery. The timer stands still while the watch
 * sleeps; it wakes nothing. All on the background thread.
 *
 * <p>The extra-bright screen, as in ssrm.jar SiopLimit: from 39.0 and from 41.0 on it may only be
 * so bright, each until it is 4 degrees cooler. How bright stands in the display's own file
 * (thermalThrottling: light, moderate); Android's heat service passes the level on to the display.
 * It goes in as a temperature of the display, which nothing else in the system looks at.
 */
final class R930Heat implements Runnable {
    static String sTemp = "/sys/class/sec/sec-ap-thermistor/temperature";
    static String sCpu = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq",
                  sCpuTable =
                          "/sys/devices/system/cpu/cpufreq/policy0/scaling_available_frequencies";
    static String sGpu = "/sys/kernel/gpu/gpu_max_clock",
                  sGpuTable = "/sys/kernel/gpu/gpu_freq_table";
    static final int ON = 430, OFF = 400, NEAR = 365, CPU = 1000000, GPU = 267000;
    static final long EVERY = 10000, FIRST = 300000;
    /** Screen: level 1 and 2 begin and end here; Android calls them light and moderate. */
    static final int[] DIM = {390, 410}, DIM_OFF = {350, 370};
    /** The name in the display's file (tempSensor); Android compares it. */
    static final String SCREEN = "r930-screen";

    private final Handler handler;
    private final long begin = SystemClock.uptimeMillis();
    private boolean limited, looking;
    private int battery, dim;

    R930Heat(Handler h) {
        handler = h;
    }

    /**
     * After a restart of the interface the old limit may still be in force; then it is ours to
     * take back.
     */
    void start() {
        limited = number(sCpu) == CPU || number(sGpu) == GPU;
        if (limited)
            look(0);
    }

    /** A battery report, in tenths of a degree. */
    void battery(int tenths) {
        battery = tenths;
        if (tenths >= NEAR && !looking)
            look(Math.max(0, begin + FIRST - SystemClock.uptimeMillis()));
    }

    private void look(long delay) {
        looking = true;
        handler.postDelayed(this, delay);
    }

    @Override
    public void run() {
        int t = number(sTemp); // -1: not readable; then everything stays as it is, as with Samsung
        if (t >= ON)
            set(true, t);
        else if (t >= 0 && t < OFF && limited)
            set(false, t);
        if (t >= 0)
            screen(level(dim, t), t);
        looking = false;
        if (limited || dim > 0 || battery >= NEAR)
            look(EVERY);
    }

    /**
     * Written again at every look while it is hot, in case Samsung's boost service has started
     * anew and put its own value in.
     */
    private void set(boolean on, int t) {
        boolean ok =
                write(sCpu, on ? CPU : top(sCpuTable)) & write(sGpu, on ? GPU : top(sGpuTable));
        if (on != limited)
            Log.i(R930Spo2.TAG,
                    "heat " + t + (on ? ": limited" : ": full speed")
                            + (ok ? "" : ", not complete"));
        limited = on || !ok; // full speed not written: tried again at the next look
    }

    /** Samsung's findIndex(): up at the upper marks, down only below the lower ones. */
    static int level(int now, int t) {
        int up = t >= DIM[1] ? 2 : t >= DIM[0] ? 1 : 0;
        int keep = t >= DIM_OFF[1] ? 2 : t >= DIM_OFF[0] ? 1 : 0;
        return Math.max(up, Math.min(now, keep));
    }

    private void screen(int level, int t) {
        if (level == dim)
            return;
        try {
            // the way a temperature takes that comes from a driver; the shell's command does the
            // same, but only for the shell
            IBinder b = ServiceManager.getService("thermalservice");
            Field f = b.getClass().getDeclaredField("this$0");
            f.setAccessible(true);
            Object service = f.get(b);
            service.getClass()
                    .getMethod("onTemperatureChanged", Temperature.class, boolean.class)
                    .invoke(service,
                            new Temperature(t / 10f, Temperature.TYPE_DISPLAY, SCREEN, level),
                            true);
            Log.i(R930Spo2.TAG, "heat " + t + ": screen level " + level);
        } catch (Throwable e) {
            Log.e(R930Spo2.TAG, "heat: screen", e);
            return; // tried again at the next look
        }
        dim = level;
    }

    private static boolean write(String path, int value) {
        if (value <= 0)
            return false;
        try (RandomAccessFile w = new RandomAccessFile(path, "rw")) {
            w.writeBytes(Integer.toString(value));
            return true;
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "heat: " + path, t);
            return false;
        }
    }

    /** The highest speed the driver offers. */
    private static int top(String path) {
        int m = -1;
        try {
            for (String s : line(path).split("\\s+")) m = Math.max(m, Integer.parseInt(s));
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "heat: " + path, t);
            return -1;
        }
        return m;
    }

    private static int number(String path) {
        try {
            return Integer.parseInt(line(path));
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String line(String path) throws Exception {
        try (RandomAccessFile r = new RandomAccessFile(path, "r")) {
            String s = r.readLine();
            return s == null ? "" : s.trim();
        }
    }
}

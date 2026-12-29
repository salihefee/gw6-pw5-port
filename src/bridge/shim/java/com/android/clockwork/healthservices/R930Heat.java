// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.io.RandomAccessFile;

/**
 * R930: Samsung's heat limit for this watch (SSRM: siop_s5e5515.xml "400:430", ssrm.jar
 * MainController and TempBaseLimiter), which Pixel's system does not have. From 43.0 degrees at the
 * processor's sensor on: processor at most 1.0 GHz, graphics 267 MHz. Below 40.0: full speed again.
 * Every 10 s, not in the first 5 minutes. Samsung also looks every 30 s while the battery is cool.
 * Here nothing runs then: the battery report starts the looking at 38.0, and Samsung's own log
 *  never has the processor more than 2.1 above the battery. The timer stands still while the watch
 * sleeps; it wakes nothing. All on the background thread.
 */
final class R930Heat implements Runnable {
    static String sTemp = "/sys/class/sec/sec-ap-thermistor/temperature";
    static String sCpu = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq",
                  sCpuTable =
                          "/sys/devices/system/cpu/cpufreq/policy0/scaling_available_frequencies";
    static String sGpu = "/sys/kernel/gpu/gpu_max_clock",
                  sGpuTable = "/sys/kernel/gpu/gpu_freq_table";
    static final int ON = 430, OFF = 400, NEAR = 380, CPU = 1000000, GPU = 267000;
    static final long EVERY = 10000, FIRST = 300000;

    private final Handler handler;
    private final long begin = SystemClock.uptimeMillis();
    private boolean limited, looking;
    private int battery;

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
        looking = false;
        if (limited || battery >= NEAR)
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

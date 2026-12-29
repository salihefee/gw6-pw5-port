// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.FileUtils;
import android.os.Handler;
import android.util.Log;
import java.io.File;
import java.io.RandomAccessFile;

/**
 * R930: the battery's age, which Samsung's BatteryService counts and tells the charger driver (it
 * lowers the charging voltage with age); Pixel's has neither. Samsung's rule: percent points lost,
 * on or off the charger, are added up; from 10 on, and at shutdown, they go into the file; the
 * driver gets a hundredth of it. Everything runs on the background thread. The file is written in
 * place, never emptied first, and never on a guess: see read().
 */
final class R930Age extends BroadcastReceiver {
    static String sFile = "/efs/FactoryApp/batt_discharge_level",
                  sNode = "/sys/class/power_supply/battery/battery_cycle";
    static final int STEP = 10;

    private int last; // as Samsung's: 0 at start, so the first report never counts
    private long lost;

    /** What Samsung's BatteryService does when it is made. */
    void start(Context c, Handler h) {
        try {
            c.registerReceiver(this, new IntentFilter(Intent.ACTION_SHUTDOWN), null, h);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "age: shutdown", t);
        }
        try {
            long n = read();
            if (n == 0)
                write(sFile, n = 1);
            tell(n);
            Log.i(R930Spo2.TAG, "age " + n);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "age: start", t);
        }
    }

    /** A battery report. */
    void level(int now) {
        if (now < 0 || now == last)
            return;
        if (now < last)
            lost += last - now;
        last = now;
        if (lost >= STEP)
            save();
    }

    /**
     * Shutdown. Android waits for this receiver, so the points are in the file before it goes on.
     */
    @Override
    public void onReceive(Context c, Intent i) {
        save();
    }

    private void save() {
        if (lost <= 0)
            return;
        try {
            long n = Math.max(read(), 1) + lost;
            write(sFile, n);
            lost = 0; // only now: after an error they stay and go in with the next loss
            tell(n);
            Log.i(R930Spo2.TAG, "age " + n);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "age: save", t);
        }
    }

    /**
     * The number in the file; 0 if there is none (no file, empty, not above 0: Samsung starts at 1
     * then). A file that is there but cannot be read or understood is an error and stays as it is;
     * Samsung would start at 1 there too and lose the count.
     */
    private static long read() throws Exception {
        File f = new File(sFile);
        if (!f.exists())
            return 0;
        String s;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            s = r.length() == 0 ? "0" : r.readLine().trim();
        }
        FileUtils.setPermissions(sFile, 0660, 1000, 1007);
        return Math.max(Long.parseLong(s), 0);
    }

    /**
     * Samsung's way: over the old number, in one piece. The number only grows, so nothing of the
     * old one is left behind it.
     */
    private static void write(String path, long n) throws Exception {
        try (RandomAccessFile w = new RandomAccessFile(path, "rw")) {
            w.seek(0);
            w.writeBytes(n + "\n");
        }
        if (path.equals(sFile))
            FileUtils.setPermissions(path, 0660, 1000, 1007);
    }

    /** An error here must not touch the count. */
    private static void tell(long n) {
        try {
            if (new File(sNode).exists())
                write(sNode, n / 100);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "age: driver", t);
        }
    }
}

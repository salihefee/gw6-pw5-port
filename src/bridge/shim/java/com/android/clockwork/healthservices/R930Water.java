// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.content.Context;
import android.os.WearModeManagerInternal;
import android.util.Log;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.google.wear.services.submersion.SubmersionNotifier;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * R930: Samsung plays the water ejection sound whenever Water lock is ended by its button. Pixel's
 * SystemUI does so if it was told that the watch is under water; its own detection needs Pixel's
 * touch driver. So Water lock counts as under water: the level goes to SystemUI over Pixel's own
 * interface, which then plays the sound at the right moment, and not if the emergency screen or
 * heat ends the lock.
 */
final class R930Water implements Executor, Consumer<Object> {
    static final String MODE = "touch_lock";
    /** Pixel's levels: 0 dry, 3 fully under water. */
    static final int DRY = 0, FULL = 3;
    private static R930Water sWater;

    private final SubmersionNotifier notifier;
    private boolean on;

    private R930Water(Context c) {
        notifier = new SubmersionNotifier(c);
    }

    /** At the end of the start: SystemUI can be reached. The mode service reports the state. */
    static synchronized void start() {
        if (sWater != null)
            return;
        try {
            WearModeManagerInternal m = LocalServices.getService(WearModeManagerInternal.class);
            if (m == null) {
                Log.w(R930Spo2.TAG, "no mode service for " + MODE);
                return;
            }
            Class<?> at = Class.forName("android.app.ActivityThread");
            Context c = (Context) at.getMethod("getSystemContext")
                                .invoke(at.getMethod("currentActivityThread").invoke(null));
            R930Water w = new R930Water(c);
            m.addActiveStateChangeListener(MODE, w, w);
            sWater = w;
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, MODE, t);
        }
    }

    @Override
    public void execute(Runnable r) {
        BackgroundThread.getHandler().post(r);
    }

    @Override
    public void accept(Object state) {
        boolean now = Boolean.TRUE.equals(state);
        if (now == on)
            return;
        on = now;
        try {
            notifier.notifySubmersionLevel(on ? FULL : DRY);
            Log.i(R930Spo2.TAG, "water lock " + (on ? "on" : "off"));
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, MODE, t);
        }
    }
}

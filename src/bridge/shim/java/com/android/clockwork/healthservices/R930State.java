// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemProperties;
import android.os.WearModeManagerInternal;
import android.provider.Settings;
import android.util.Log;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * R930: the device state that Samsung's chips are told about, collected where stock collects it
 * (system_server; stock: TimeSync, PowerSave, Position and SemInputDeviceManagerService) and
 * published as one property, on which r930night (sensor chip) and r930touch (touch chip) wait. No
 * polling. debug.r930.state = "bedtime saver button wrist plugged touch". The screen state has
 * Android's own property, debug.tracing.screen_state. debug.r930.bezel = touch bezel, for
 * r930touch.
 */
final class R930State extends ContentObserver implements Runnable {
    static final String PROPERTY = "debug.r930.state", BEZEL_PROPERTY = "debug.r930.bezel";
    /** Pixel's names for Samsung's wrist and button positions, and Touch-to-wake. */
    static final String POSITION = "wear_wrist_orientation_mode", TOUCH = "ambient_touch_to_wake";
    /** Samsung's own setting and default (on); Pixel's Settings has no switch for it. */
    static final String BEZEL = "setting_touch_bezel_on";
    private static R930State sState;

    private final Context context;
    /**
     * Samsung's setting_bedtime_mode_running_state and low_power say what is in force. On Pixel
     * only the mode service knows that; its settings are wishes.
     */
    private final Mode bedtime = new Mode("bedtime_mode"), saver = new Mode("battery_saver");
    private final R930Age age = new R930Age();
    private final R930Heat heat = new R930Heat(BackgroundThread.getHandler());
    private int plugged;
    private String last, lastBezel;

    private R930State(Context c, Handler h) {
        super(h);
        context = c;
    }

    /**
     * Hook: the health service has reached the driver. The settings and the broadcasts are up by
     * then; called again after a driver restart.
     */
    static synchronized void start() {
        if (sState != null)
            return;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Context c = (Context) at.getMethod("getSystemContext")
                                .invoke(at.getMethod("currentActivityThread").invoke(null));
            sState = new R930State(c, BackgroundThread.getHandler());
            BackgroundThread.getHandler().post(sState);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "state", t);
        }
    }

    /**
     * Hook: the health service hears of the start phases. From 500 on all services are there, the
     * mode service too; the driver may be reached before it is. 1000: the start is complete.
     */
    static void phase(int phase) {
        if (phase < 500)
            return;
        try {
            start();
            R930State s = sState;
            if (s != null)
                BackgroundThread.getHandler().post(() -> {
                    s.bedtime.listen();
                    s.saver.listen();
                });
            if (phase >= 1000)
                R930Water.start();
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "phase", t);
        }
    }

    /**
     * One mode of the mode service. It reports the present state after listen() and every change,
     * whoever or whatever made it.
     */
    private final class Mode implements Executor, Consumer<Object> {
        final String id;
        boolean on, listening;

        Mode(String id) {
            this.id = id;
        }

        void listen() {
            if (listening)
                return;
            try {
                WearModeManagerInternal m = LocalServices.getService(WearModeManagerInternal.class);
                if (m == null) {
                    Log.w(R930Spo2.TAG, "no mode service for " + id);
                    return;
                }
                m.addActiveStateChangeListener(id, this, this);
                listening = true;
            } catch (Throwable t) {
                Log.e(R930Spo2.TAG, id, t);
            }
        }

        @Override
        public void execute(Runnable r) {
            BackgroundThread.getHandler().post(r);
        }

        @Override
        public void accept(Object state) {
            on = Boolean.TRUE.equals(state);
            publish();
        }
    }

    @Override
    public void run() {
        age.start(context, BackgroundThread.getHandler());
        heat.start();
        try {
            ContentResolver r = context.getContentResolver();
            for (String n : new String[] {POSITION, TOUCH, BEZEL})
                r.registerContentObserver(Settings.Global.getUriFor(n), false, this);
            // Android's battery report, not "power connected": that one does not come if the watch
            // starts on the charger. It is only looked at, it wakes nothing.
            BroadcastReceiver power = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    plugged(i);
                    age.level(i.getIntExtra("level", -1));
                    heat.battery(i.getIntExtra("temperature", 0));
                }
            };
            Intent now =
                    context.registerReceiver(power, new IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                            null, BackgroundThread.getHandler());
            if (now != null) {
                plugged = now.getIntExtra("plugged", 0);
                age.level(now.getIntExtra("level", -1));
                heat.battery(now.getIntExtra("temperature", 0));
            }
            publish();
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "state", t);
        }
    }

    /** 0 not charging, 4 wireless. */
    private void plugged(Intent i) {
        int p = i.getIntExtra("plugged", 0);
        if (p != plugged) {
            plugged = p;
            publish();
        }
    }

    @Override
    public void onChange(boolean self, Uri uri) {
        publish();
    }

    private void publish() {
        try {
            ContentResolver r = context.getContentResolver();
            String s = text(bedtime.on ? 1 : 0, saver.on ? 1 : 0,
                    Settings.Global.getInt(r, POSITION, 0), plugged,
                    Settings.Global.getInt(r, TOUCH, 1));
            if (!s.equals(last)) {
                SystemProperties.set(PROPERTY, s);
                last = s;
                Log.i(R930Spo2.TAG, "state " + s);
            }
            String b = Settings.Global.getInt(r, BEZEL, 1) != 0 ? "1" : "0";
            if (!b.equals(lastBezel)) {
                SystemProperties.set(BEZEL_PROPERTY, b);
                lastBezel = b;
                Log.i(R930Spo2.TAG, "touch bezel " + b);
            }
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "state", t);
        }
    }

    /**
     * Pixel's position: 0 left wrist, 1 left wrist turned by 180 degrees, 2 right, 3 right turned.
     * Samsung's: button 1 right side, 0 left; wrist 0 left, 1 right.
     */
    static String text(int bedtime, int saver, int position, int plugged, int touch) {
        int p = position < 0 || position > 3 ? 0 : position;
        return (bedtime == 1 ? 1 : 0) + " " + (saver == 1 ? 1 : 0) + " " + (1 - (p & 1)) + " "
                + (p >> 1) + " " + plugged + " " + (touch != 0 ? 1 : 0);
    }
}

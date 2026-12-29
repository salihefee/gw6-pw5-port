// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.app.AlarmManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.view.Display;
import com.android.internal.os.BackgroundThread;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * R930: the Android side of R930Aod. Off unless debug.r930.aod=1. Any error: request back to DOZE
 * and never again until a restart.
 */
public final class R930AodSys implements R930Aod.Sys, Runnable, AlarmManager.OnAlarmListener {
    private static final String TAG = "R930Aod";
    private static final int CHECK = 0, SETTLED = 1;
    private static R930AodSys sSys;
    private static volatile boolean sBroken;
    private static final R930AodSys sCheck = new R930AodSys(CHECK),
                                    sSettled = new R930AodSys(SETTLED);

    private final int what;
    private R930Aod rule;
    private Object pms, lock, internal;
    private Field state, bright, normal;
    private Method set, committed;
    private Display display;
    private AlarmManager alarms;
    private PowerManager.WakeLock cpu, draw;

    private R930AodSys(int what) {
        this.what = what;
    }

    static boolean wanted() {
        return !sBroken && "1".equals(SystemProperties.get("debug.r930.aod", ""));
    }

    /** Hook: DisplayOffloadService's display listener. */
    public static void changed() {
        if (sSys == null && !wanted())
            return; // never switched on: do nothing at all
        BackgroundThread.getHandler().post(sCheck);
    }

    /**
     * Hook: WearAsyncDisplayOffloader.startOffload. No chip draws for us, so Android must not
     * believe that one does (it would stop the clock).
     */
    public static boolean noOffload() {
        return wanted();
    }

    private static R930AodSys sys() throws Exception {
        if (sSys == null) {
            R930AodSys x = new R930AodSys(CHECK);
            x.init();
            sSys = x;
        }
        return sSys;
    }

    private void init() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Context c = (Context) at.getMethod("getSystemContext")
                            .invoke(at.getMethod("currentActivityThread").invoke(null));
        ClassLoader l = R930AodSys.class.getClassLoader();
        Class<?> pmi = Class.forName("android.os.PowerManagerInternal", false, l);
        internal = Class.forName("com.android.server.LocalServices", false, l)
                           .getMethod("getService", Class.class)
                           .invoke(null, pmi);
        set = pmi.getMethod("setDozeOverrideFromDreamManager", int.class, int.class, float.class,
                boolean.class);
        pms = field(internal.getClass(), "this$0").get(internal);
        lock = field(pms.getClass(), "mLock").get(pms);
        state = field(pms.getClass(), "mDozeScreenStateOverrideFromDreamManager");
        bright = field(pms.getClass(), "mDozeScreenBrightnessOverrideFromDreamManager");
        normal = field(pms.getClass(), "mUseNormalBrightnessForDoze");
        display = ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(0);
        committed = Display.class.getMethod("getCommittedState");
        alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PowerManager p = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        cpu = p.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "r930:aod");
        cpu.setReferenceCounted(false);
        draw = p.newWakeLock(128, "r930:aod-draw");
        draw.setReferenceCounted(false); // DRAW_WAKE_LOCK
        if (lock == null || display == null)
            throw new IllegalStateException("lock or display missing");
        rule = new R930Aod(this);
        Log.i(TAG, "ready");
    }

    private static Field field(Class<?> c, String n) throws Exception {
        Field f = c.getDeclaredField(n);
        f.setAccessible(true);
        return f;
    }

    private static void fail(Throwable t) {
        sBroken = true;
        Log.e(TAG, "switched off", t);
        R930AodSys x = sSys;
        if (x == null)
            return;
        try {
            x.swap(4, 3);
        } catch (Throwable u) {
            Log.e(TAG, "back to DOZE", u);
        }
        try {
            x.minute(false);
            x.settle(-1);
            x.awake(0);
        } catch (Throwable u) {
            Log.e(TAG, "clean up", u);
        }
    }

    @Override
    public void run() {
        if (sBroken)
            return;
        try {
            R930AodSys x = sys();
            if (what == SETTLED)
                x.rule.settled();
            else
                x.rule.check();
        } catch (Throwable t) {
            fail(t);
        }
    }

    @Override
    public void onAlarm() {
        if (!sBroken)
            try {
                rule.minute();
            } catch (Throwable t) {
                fail(t);
            }
    }

    @Override
    public boolean on() {
        return wanted();
    }

    @Override
    public int asked() {
        try {
            synchronized (lock) {
                return state.getInt(pms);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public int shown() {
        try {
            return (Integer) committed.invoke(display);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean swap(int from, int to) {
        try {
            synchronized (lock) { // the power manager's own lock: the dream cannot ask for
                                  // something else in between
                if (state.getInt(pms) != from)
                    return false;
                set.invoke(internal, to, 1, bright.getFloat(pms), normal.getBoolean(pms));
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Log.i(TAG, from + " -> " + to);
        return true;
    }

    @Override
    public void awake(long ms) {
        if (ms > 0)
            cpu.acquire(ms);
        else if (cpu.isHeld())
            cpu.release();
    }

    @Override
    public void draw(long ms) {
        draw.acquire(ms);
    }

    @Override
    public void settle(long ms) {
        Handler h = BackgroundThread.getHandler();
        h.removeCallbacks(sSettled);
        if (ms >= 0)
            h.postDelayed(sSettled, ms);
    }

    @Override
    public void minute(boolean run) {
        alarms.cancel(this);
        if (run)
            alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 60000L - System.currentTimeMillis() % 60000L,
                    TAG, this, BackgroundThread.getHandler());
    }
}

// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import com.android.internal.os.BackgroundThread;
import com.google.android.clockwork.healthservices.types.DataUpdate;
import com.google.android.clockwork.healthservices.types.MetricData;
import com.google.android.clockwork.healthservices.types.MetricValue;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import vendor.google_clockwork.healthservices.AggregationConfigWithStartInfo;
import vendor.google_clockwork.healthservices.DataTypeOffset;
import vendor.google_clockwork.healthservices.MetricOffset;
import vendor.google_clockwork.healthservices.MetricsMapping;
import vendor.google_clockwork.healthservices.StatsOffset;

/**
 * R930: offers Fitbit's blood oxygen (65538), sleep records (65539), zone minutes (65537), skin
 * temperature (65540) and cardio load (65545) to Google's health service. Samsung's driver uses the
 * same numbers for other things (step counter, heart rate sensor), so they never go to the driver
 * and are never accepted from it. It sends the live heart rate as Fitbit's upload records
 * (R930Heart). Whole nights: R930Auto. Zone minutes, cardio load, Fitbit's settings: R930Day.
 *  Energy burned, a public number (3) that Samsung's driver lists but never delivers: R930Energy.
 */
public final class R930Spo2 implements Runnable {
    static final String TAG = "R930Spo2";
    static final int OXYGEN = 65538, SLEEP = 65539, WARM = 65540;
    static final int[] TYPES = {OXYGEN, SLEEP, WARM, R930Day.ZONES, R930Day.LOAD};
    static volatile HealthService sService;
    /** What Fitbit has asked for, one bit per entry of TYPES. */
    static volatile int sWanted;
    /**
     * Wanted before this start of the interface and not asked for again yet; counts until Fitbit
     * has had time to ask.
     */
    static int sBefore = -1, sSaved = -1;
    static long sFirst; // time since boot of Fitbit's first request, 0: none yet
    static final long SETTLE = 30 * 60000L;
    /**
     * The array that is ours, so that the filter for the driver's values lets exactly this one
     * through.
     */
    static volatile DataUpdate[] sOwn;
    static final int HEART = Integer.MIN_VALUE, DAY = HEART + 1, WANT = HEART + 2,
                     BURNT = HEART + 3;
    static volatile boolean sSettled; // the end of that time has been acted on
    static int sDropped;
    final int mFlushId;

    R930Spo2(int flushId) {
        mFlushId = flushId;
    }

    /**
     * Off switch, read before anything is announced: setprop debug.r930.spo2 0, then restart the
     * interface.
     */
    static boolean on() {
        return !"0".equals(SystemProperties.get("debug.r930.spo2", ""));
    }

    /** Off switch for the heart rate records alone: setprop debug.r930.hr 0. */
    static boolean heartOn() {
        return on() && (sWanted & 2) != 0 && !"0".equals(SystemProperties.get("debug.r930.hr", ""));
    }

    /** Off switch for zone minutes and cardio load alone: setprop debug.r930.day 0. */
    static boolean dayOn() {
        return on() && (sWanted & 24) != 0
                && !"0".equals(SystemProperties.get("debug.r930.day", ""));
    }

    /** Off switch for energy burned alone: setprop debug.r930.energy 0. */
    static boolean energyOn() {
        return on() && !"0".equals(SystemProperties.get("debug.r930.energy", ""));
    }

    static boolean has(int[] a, int type) {
        if (a != null)
            for (int x : a)
                if (x == type)
                    return true;
        return false;
    }

    static boolean wanted(int type) {
        return (bits(new int[] {type}) & sWanted) != 0;
    }

    /**
     * Numbers whose meaning every maker sets for itself. Samsung's driver uses them its own way,
     * Google's apps read them as the Pixel's: raw bytes under 65537 crashed the watch face. None of
     * them passes between the two (before version 8 a patched driver hid them).
     */
    static boolean alien(int x) {
        return x >= 0x10001 && x <= 0x1000f || x >= 0x20001 && x <= 0x2000f;
    }

    static int[] clean(int[] a) {
        int n = 0;
        int[] b = new int[a.length];
        for (int x : a)
            if (!alien(x))
                b[n++] = x;
        return n == a.length ? a : Arrays.copyOf(b, n);
    }

    /**
     * With our numbers in place of the driver's. Switched off: only the two that Wear Services
     * asks for in any case; no value follows.
     */
    static int[] offer(int[] a) {
        if (a == null)
            return a;
        if (on())
            return with(clean(a));
        int m = bits(a) & 24;
        a = clean(a);
        for (int i = 3; i < 5; i++)
            if ((m & 1 << i) != 0) {
                a = Arrays.copyOf(a, a.length + 1);
                a[a.length - 1] = TYPES[i];
            }
        return a;
    }

    /** Our numbers in the list, as bits. */
    static int bits(int[] a) {
        int m = 0;
        if (a != null)
            for (int x : a)
                for (int i = 0; i < TYPES.length; i++)
                    if (x == TYPES[i])
                        m |= 1 << i;
        return m;
    }

    static int[] with(int[] a) {
        if (a == null)
            return a;
        int m = bits(a);
        for (int i = 0; i < TYPES.length; i++)
            if ((m & 1 << i) == 0) {
                a = Arrays.copyOf(a, a.length + 1);
                a[a.length - 1] = TYPES[i];
            }
        return a;
    }

    public static void attach(HealthService s) {
        sService = s;
        R930State.start();
        Log.i(TAG, "attached, announce=" + on());
    }

    public static int[] announce(int[] a) {
        try {
            return offer(a);
        } catch (Throwable t) {
            Log.e(TAG, "announce", t);
            return a;
        }
    }

    /** Our numbers only in the passive entry (exercise type 0); the driver's own go everywhere. */
    public static MetricsMapping[] announce(MetricsMapping[] a) {
        try {
            if (a == null)
                return a;
            int n = 0;
            for (MetricsMapping m : a) {
                if (m == null || m.dataTypes == null)
                    continue;
                boolean passive = false;
                if (m.exerciseTypes != null)
                    for (int e : m.exerciseTypes) passive |= e == 0;
                m.dataTypes = passive ? offer(m.dataTypes) : clean(m.dataTypes);
                if (passive)
                    n++;
            }
            Log.i(TAG, "announced in " + n + " of " + a.length + " lists");
        } catch (Throwable t) {
            Log.e(TAG, "announce", t);
        }
        return a;
    }

    /**
     * True if the request holds nothing but such numbers, so the driver must not be called at all.
     */
    public static boolean only(int[] a) {
        if (a == null || a.length == 0)
            return false;
        for (int x : a)
            if (!alien(x))
                return false;
        return true;
    }

    public static int[] strip(int[] a) {
        return a == null ? a : clean(a);
    }

    static boolean ours(DataTypeOffset o) { // a variant: the number is inside its value
        Object v = o == null ? null : o._value;
        return (v instanceof MetricOffset && alien(((MetricOffset) v).dataType))
                || (v instanceof StatsOffset && alien(((StatsOffset) v).dataType));
    }

    public static DataTypeOffset[] strip(DataTypeOffset[] a) {
        if (a == null)
            return a;
        int n = 0;
        for (DataTypeOffset o : a)
            if (!ours(o))
                n++;
        if (n == a.length)
            return a;
        DataTypeOffset[] b = new DataTypeOffset[n];
        n = 0;
        for (DataTypeOffset o : a)
            if (!ours(o))
                b[n++] = o;
        return b;
    }

    /** Aggregations keep their entry (its id is expected back), only our numbers are taken out. */
    public static AggregationConfigWithStartInfo[] strip(AggregationConfigWithStartInfo[] a) {
        if (a != null)
            for (AggregationConfigWithStartInfo c : a)
                if (c != null && c.aggregationConfig != null) {
                    c.aggregationConfig.dataTypes = strip(c.aggregationConfig.dataTypes);
                    c.aggregationConfig.offsets = strip(c.aggregationConfig.offsets);
                }
        return a;
    }

    public static void started(int[] a) {
        try {
            long now = SystemClock.elapsedRealtime();
            if (has(a, R930Day.STEPS))
                R930Day.live.counting(now);
            if (has(a, R930Energy.TYPE) && energyOn()) {
                R930Energy.live.start(
                        now, System.currentTimeMillis() - now, has(a, R930Energy.STEPS));
                Log.i(TAG, "energy requested");
            }
        } catch (Throwable t) {
            Log.e(TAG, "energy", t);
        }
        int m = bits(a);
        if (m == 0)
            return;
        synchronized (R930Spo2.class) {
            if (sFirst == 0)
                sFirst = Math.max(1, SystemClock.elapsedRealtime());
            sWanted |= m;
        }
        Log.i(TAG, "start requested " + Arrays.toString(a));
        try {
            later(WANT);
        } catch (Throwable t) {
            Log.e(TAG, "wanted", t);
        }
        try {
            R930Auto.start();
        } catch (Throwable t) {
            Log.e(TAG, "night", t);
        }
    }

    /**
     * One message (SiteData) to Google's health service, as if the driver had delivered it now;
     * the real times are inside.
     */
    static void send(int type, byte[] message) {
        send(new int[] {type}, new byte[][] {message});
    }

    static void send(int[] type, byte[][] message) {
        send(type, message, null);
    }

    /** @param nanos time since boot */
    private static DataUpdate update(int type, long nanos, MetricValue v) {
        MetricData m = new MetricData();
        m.dataType = type;
        m.elapsedTimeSinceBootNanos = nanos;
        m.metricValue = v;
        DataUpdate u = new DataUpdate();
        u.metricData = m;
        return u;
    }

    /** @param at when each message was true, UTC ms, or null for now */
    static void send(int[] type, byte[][] message, long[] at) {
        HealthService s = sService;
        if (s == null) {
            Log.e(TAG, "not sent: no service");
            return;
        }
        DataUpdate[] a = new DataUpdate[type.length];
        long now = SystemClock.elapsedRealtimeNanos(), utc = System.currentTimeMillis();
        for (int i = 0; i < a.length; i++) {
            MetricValue v = new MetricValue();
            v.type = 2;
            v.byteArrayValue = message[i];
            a[i] = update(type[i],
                    at == null ? now : now - Math.min(Math.max(0, utc - at[i]), 3600000L) * 1000000,
                    v);
        }
        sOwn = a;
        try {
            s.onDataUpdate(a);
        } finally {
            sOwn = null;
        }
        for (int i = 0; i < a.length; i++)
            Log.i(TAG, "sent " + message[i].length + " bytes as " + type[i]);
    }

    public static void stopped(int[] a) {
        if (has(a, R930Day.STEPS))
            R930Day.live.deaf();
        if (has(a, R930Energy.TYPE)) {
            R930Energy.live.stop();
            Log.i(TAG, "energy stopped");
        }
        int m = bits(a);
        if (m == 0)
            return;
        synchronized (R930Spo2.class) {
            before();
            sWanted &= ~m;
            sBefore &= ~m;
        }
        Log.i(TAG, "stop requested " + Arrays.toString(a));
        try {
            later(WANT);
        } catch (Throwable t) {
            Log.e(TAG, "wanted", t);
        }
    }

    /**
     * Fitbit asks for its numbers one by one, minutes after a start. From then on, what it has not
     * asked for is not wanted.
     */
    static synchronized boolean settled() {
        return sFirst != 0 && SystemClock.elapsedRealtime() - sFirst >= SETTLE;
    }

    /**
     * Called with every delivery of the driver and every flush: the first one after that time
     * makes the wishes final. A timer would stand still while the watch sleeps.
     */
    static void settle() {
        if (!sSettled && settled()) {
            sSettled = true;
            later(WANT);
        }
    }

    private static void before() { // under the class lock
        if (sBefore >= 0)
            return;
        sBefore = 0;
        try {
            byte[] b = Files.readAllBytes(new File(R930Auto.sDir, "want").toPath());
            if (b.length == 1)
                sSaved = sBefore = b[0] & 31;
        } catch (java.io.IOException e) { /* none yet */
        }
    }

    /**
     * Leaves what Fitbit wants in a file for the recorder, which measures blood oxygen and skin
     * temperature only then, as the Pixel's chip does.
     */
    static synchronized void save() throws java.io.IOException {
        before();
        if (settled())
            sBefore = 0;
        int w = sWanted | sBefore;
        if (w == sSaved)
            return;
        R930Auto.sDir.mkdirs();
        R930Day.write(new File(R930Auto.sDir, "want"), new byte[] {(byte) w});
        sSaved = w;
        Log.i(TAG, "wanted now " + w);
    }

    /**
     * The driver never saw this flush, so report it as finished ourselves, after the caller has
     * received its id.
     */
    public static void flushed(int id) {
        try {
            BackgroundThread.getHandler().postDelayed(new R930Spo2(id), 200L);
        } catch (Throwable t) {
            Log.e(TAG, "flush", t);
        }
    }

    /**
     * Google wants everything that is waiting (Fitbit does so before an upload): the chip then
     * delivers its records too.
     */
    public static void flushing() {
        try {
            settle();
        } catch (Throwable t) {
            Log.e(TAG, "wanted", t);
        }
        try {
            R930Auto.check();
        } catch (Throwable t) {
            Log.e(TAG, "night", t);
        }
        burn(NONE);
        try {
            if (heartOn())
                BackgroundThread.getHandler().postDelayed(new R930Spo2(HEART), 0L);
        } catch (Throwable t) {
            Log.e(TAG, "flushing", t);
        }
    }

    /** Fitbit's settings and the body profile, on their way to the driver, which ignores them. */
    public static void configured(int id, byte[] b) {
        try {
            if (on() && (id == 1 || id == 3)) {
                Log.i(TAG,
                        "setting " + id + (R930Day.live.configure(id, b) ? " taken" : " not used"));
                later(DAY);
            }
            if (on() && id == 3) {
                R930Energy.live.configure(id, b);
                later(BURNT);
            }
        } catch (Throwable t) {
            Log.e(TAG, "setting", t);
        }
    }

    public static void profile(float cm, float kg, int years, byte sex) {
        try {
            if (on()) {
                Log.i(TAG,
                        "profile"
                                + (R930Day.live.profile(cm, kg, years, sex) ? " taken"
                                                                            : " not used"));
                later(DAY);
                R930Energy.live.profile(cm, kg, years, sex);
                later(BURNT);
            }
        } catch (Throwable t) {
            Log.e(TAG, "profile", t);
        }
    }

    static void later(int what) {
        BackgroundThread.getHandler().postDelayed(new R930Spo2(what), 0L);
    }

    private static final DataUpdate[] NONE = {};

    /** Lets energy burned look at a delivery, or only at the time. */
    static void burn(DataUpdate[] a) {
        try {
            if (!energyOn())
                return;
            long now = SystemClock.elapsedRealtime();
            if (R930Energy.live.heard(a, now, System.currentTimeMillis() - now))
                later(BURNT);
        } catch (Throwable t) {
            Log.e(TAG, "energy", t);
        }
    }

    static void heard(DataUpdate[] a) {
        try {
            settle();
        } catch (Throwable t) {
            Log.e(TAG, "wanted", t);
        }
        burn(a);
        if (!dayOn())
            R930Day.live.deaf();
        try {
            if (dayOn()
                    && (R930Day.live.heard(
                                a, System.currentTimeMillis() - SystemClock.elapsedRealtime())
                            | R930Day.live.want() != R930Motion.live.asked))
                later(DAY);
            else if (R930Motion.live.asked && !dayOn())
                later(DAY);
        } catch (Throwable t) {
            Log.e(TAG, "day", t);
        }
        try {
            if (!heartOn())
                return;
            long now = SystemClock.elapsedRealtime();
            if (R930Heart.live.heard(a, System.currentTimeMillis() - now, now))
                BackgroundThread.getHandler().postDelayed(new R930Spo2(HEART), 0L);
        } catch (Throwable t) {
            Log.e(TAG, "heart", t);
        }
    }

    /** Energy burned: the running total at the end of each finished minute. */
    static void burnt() {
        java.util.List<R930Energy.Out> l = R930Energy.live.take();
        HealthService s = sService;
        for (int i = 0; s != null && i < l.size() && R930Energy.live.wanted();
                i += 100) { // after hours without a delivery: in parts
            DataUpdate[] a = new DataUpdate[Math.min(100, l.size() - i)];
            for (int k = 0; k < a.length; k++) {
                MetricValue v = new MetricValue();
                v.type = 1;
                v.floatValue = l.get(i + k).total;
                a[k] = update(R930Energy.TYPE, l.get(i + k).at * 1000000, v);
            }
            sOwn = a;
            try {
                s.onDataUpdate(a);
            } finally {
                sOwn = null;
            }
        }
        if (l.size() > 1)
            Log.i(TAG, "energy: " + l.size() + " minutes");
        R930Energy.live.save();
    }

    /** Finished minutes to Fitbit, then the day's state to its file. */
    static void day() {
        java.util.List<R930Day.Out> l = R930Day.live.take();
        for (int i = l.size(); i-- > 0;)
            if (!wanted(l.get(i).type))
                l.remove(i);
        int[] t = new int[l.size()];
        byte[][] m = new byte[t.length][];
        long[] at = new long[t.length];
        for (int i = 0; i < t.length; i++) {
            R930Day.Out o = l.get(i);
            t[i] = o.type;
            m[i] = o.message;
            at[i] = o.at;
        }
        try {
            if (t.length > 0)
                send(t, m, at);
        } finally {
            R930Day.live.save();
            motion();
        }
    }

    /** Accelerometer on or off. */
    static void motion() {
        try {
            R930Motion.live.set(dayOn() && R930Day.live.want());
        } catch (Throwable t) {
            Log.e(TAG, "motion", t);
        }
    }

    @Override
    public void run() {
        if (mFlushId == DAY) {
            try {
                day();
            } catch (Throwable t) {
                Log.e(TAG, "day", t);
            }
            return;
        }
        if (mFlushId == BURNT) {
            try {
                burnt();
            } catch (Throwable t) {
                Log.e(TAG, "energy", t);
            }
            return;
        }
        if (mFlushId == WANT) {
            try {
                save();
            } catch (Throwable t) {
                Log.e(TAG, "wanted", t);
            }
            try {
                R930Auto.check();
            } catch (Throwable t) {
                Log.e(TAG, "night", t);
            }
            return;
        }
        if (mFlushId == HEART) {
            try {
                byte[] b = R930Heart.live.take();
                if (b.length > 0)
                    send(SLEEP, b);
            } catch (Throwable t) {
                Log.e(TAG, "heart", t);
            }
            return;
        }
        try {
            HealthService s = sService;
            if (s != null)
                s.onFlushCompleted(mFlushId);
            Log.i(TAG, "flush " + mFlushId + " answered");
        } catch (Throwable t) {
            Log.e(TAG, "flush", t);
        }
    }

    static boolean ours(DataUpdate u) {
        return u != null
                && ((u.metricData != null && alien(u.metricData.dataType))
                        || (u.statsData != null && alien(u.statsData.dataType))
                        || (u.largeDataUpdate != null && alien(u.largeDataUpdate.dataType)));
    }

    /** Without the driver's energy values, if ours are being sent. */
    private static DataUpdate[] withoutEnergy(DataUpdate[] a) {
        DataUpdate[] b = null;
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            DataUpdate u = a[i];
            boolean drop = u != null && u.metricData != null
                    && u.metricData.dataType == R930Energy.TYPE && energyOn()
                    && R930Energy.live.refuse(u.metricData);
            if (drop && b == null) {
                b = Arrays.copyOf(a, a.length);
                n = i;
            }
            if (!drop && b != null)
                b[n++] = u;
        }
        return b == null ? a : n == 0 ? null : Arrays.copyOf(b, n);
    }

    /** From the driver: drops its own values with our numbers. Returns null if nothing is left. */
    public static DataUpdate[] fromDriver(DataUpdate[] a) {
        if (a == null || a == sOwn)
            return a;
        heard(a);
        a = withoutEnergy(a);
        if (a == null)
            return null;
        int n = 0;
        for (DataUpdate u : a)
            if (!ours(u))
                n++;
        if (n == a.length)
            return a;
        if (sDropped++ % 1000 == 0)
            Log.w(TAG,
                    "dropped " + (a.length - n) + " driver values with our numbers, time "
                            + sDropped);
        if (n == 0)
            return null;
        DataUpdate[] b = new DataUpdate[n];
        n = 0;
        for (DataUpdate u : a)
            if (!ours(u))
                b[n++] = u;
        return b;
    }
}

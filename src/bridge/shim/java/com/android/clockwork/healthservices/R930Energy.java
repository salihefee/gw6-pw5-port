// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import com.google.android.clockwork.healthservices.types.DataUpdate;
import com.google.android.clockwork.healthservices.types.MetricData;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * R930: energy burned (Health Services type 3), which the Pixel's health chip counts every minute
 * and Samsung's does not: its driver asks for a calorie library that the chip's firmware lacks.
 * Same rules as the chip's runCalorieCounter60sEvent, Calc_HR_Calories and Calc_Hybrid_Calories:
 *  every minute, worn or not, gets a tenfold MET value of at least 10 from steps and heart rate;
 * times the resting energy of a minute that makes kilocalories. As on the chip the value sent is
 * the running total since the request, one per minute with the minute's own time; Health Services
 *  takes the differences and finds the day. Nothing here wakes the watch: minutes are closed when
 * the driver delivers something anyway. Not known here and left out: the air pressure (stairs), arm
 * movement without steps (at most 0.1 MET), swimming strokes.
 */
final class R930Energy {
    static final int TYPE = 3, STEPS = 1, HEART = R930Heart.LIVE;
    static final long MINUTE = 60000L, HALF = 30000L, LATE = R930Day.LATE, SET = 2000L;
    static final long PACE =
            545L; // ms per step when a delivery covers more time than the walk took
    static final long RUNNING = 400L; // the chip: steps closer than this are running steps
    static final int WALK_MM = 670, RUN_MM = 1090; // the chip's fixed step lengths
    static final int COVERED = 300; // half of the 600 values of 30 s
    /**
     * Sum of the three axes' ranges in 30 s, 8192 = 1 g: the chip's steps of stillness. Below the
     * fourth in both halves: 1.0 MET whatever the heart does.
     */
    static final int[] RANGE = {1080, 1320, 1560, 1800, 2440, 3240, 4040, 6040, 8040, 16040, 24040,
            32040, 40040, 48040, 64040};
    static final int UNKNOWN = 15, STILL = 4; // unknown: also what the chip takes without values
    static final R930Energy live = new R930Energy();

    /** The running total at the end of a minute. */
    static final class Out {
        final long at;
        final float total;
        Out(long a, float t) {
            at = a;
            total = t;
        }
    }

    private static final class Minute {
        final long start;
        long end;
        int sum, count;
        final int[][] low = new int[2][3], high = new int[2][3];
        final int[] n = new int[2];
        Minute(long s, long e) {
            start = s;
            end = e;
        }

        int range(int half) {
            if (n[half] < COVERED)
                return UNKNOWN;
            int s = 0;
            for (int i = 0; i < 3; i++) s += high[half][i] - low[half][i];
            for (int i = 0; i < RANGE.length; i++)
                if (s < RANGE[i])
                    return i;
            return UNKNOWN;
        }
    }

    // ---- the body; the chip's own defaults
    int mass = 700, height = 1700, age = 35, rest = 50; // 0.1 kg, mm, years, beats
    boolean female;
    int resting = 9060; // resting kcal a minute * 10000, before anything was set
    private boolean loaded, dirty;

    // ---- the request
    private boolean wanted, sent, theirs;
    private float total;
    private final List<Out> out = new ArrayList<Out>();

    // ---- time since boot, ms
    private final ArrayDeque<Minute> minutes = new ArrayDeque<Minute>(); // the last one is open
    private long offset, seen = -1; // UTC minus time since boot; last look
    private long lastHeart = -1, lastStep = -1, lastMove = -1;
    final R930Steps steps = new R930Steps();
    private final ArrayDeque<long[]> walks = new ArrayDeque<long[]>(); // from, to, number
    private boolean sensing;
    int gait; // the last minute: 0 walked, 1 ran

    // ---------------------------------------------------------------- settings
    /**
     * Google's sex numbers: 0 male, 1 female, 2 not given (the chip: as male). Like the chip, 0
     * leaves a value as it was.
     */
    synchronized void profile(float cm, float kg, int years, int sex) {
        load();
        int h = (int) cm * 10 & 65535, m = (int) (kg * 10f) & 65535;
        if (cm > 0 && h > 0)
            height = h;
        if (kg > 0 && m > 0)
            mass = m;
        if ((years & 255) != 0)
            age = years & 255;
        female = sex == 1;
        changed();
    }

    /** Fitbit's setting 3, resting heart rate. */
    synchronized void configure(int id, byte[] b) {
        long[] f = id == 3 ? R930Day.fields(b) : null;
        if (f == null)
            return;
        load();
        if ((f[1] & 255) != 0)
            rest = (int) f[1] & 255;
        changed();
    }

    private void changed() {
        resting = resting(mass, height, age, female);
        dirty = true;
    }

    /** The chip's CalculateBmrTimes10k, with the 9060 it takes for 0. */
    static int resting(int mass, int height, int age, boolean female) {
        float x = height * 0.625f;
        x += mass * 0.999f;
        x += age * -4.92f;
        x = (female ? -161f : 5f) + x;
        int v = x < 0 ? 0 : (int) (x * 10000f / 1440f);
        return v == 0 ? 9060 : v & 65535;
    }

    void load() {
        if (loaded)
            return;
        loaded = true;
        try {
            File f = new File(R930Day.sDir, "energy.txt");
            if (!f.isFile())
                return;
            String[] s = new String(Files.readAllBytes(f.toPath()), "UTF-8").trim().split(" ");
            if (s.length != 5)
                return;
            int[] v = new int[5];
            for (int i = 0; i < 5; i++) v[i] = Integer.parseInt(s[i]);
            if (v[0] < 1 || v[0] > 65535 || v[1] < 1 || v[1] > 65535 || v[2] < 1 || v[2] > 255
                    || v[3] < 1 || v[3] > 255 || v[4] < 0 || v[4] > 1)
                return;
            mass = v[0];
            height = v[1];
            age = v[2];
            rest = v[3];
            female = v[4] == 1;
            resting = resting(mass, height, age, female);
        } catch (Throwable t) { /* the chip's defaults */
        }
    }

    synchronized void save() {
        if (!dirty)
            return;
        dirty = false;
        try {
            R930Day.write(new File(R930Day.sDir, "energy.txt"),
                    (mass + " " + height + " " + age + " " + rest + " " + (female ? 1 : 0))
                            .getBytes("UTF-8"));
        } catch (Throwable t) {
            android.util.Log.e(R930Spo2.TAG, "energy", t);
        }
    }

    // ---------------------------------------------------------------- the request
    /**
     * The total starts at 0. The chip would go on with it if asked twice without a stop; a
     * receiver that has forgotten the old total would then count everything again, and one that
     * remembers it takes a smaller value for a new start.
     *  @param counting the steps were requested as well
     */
    synchronized void start(long now, long utc, boolean counting) {
        load();
        if (counting)
            steps.started(now);
        if (theirs) {
            minutes.clear();
            walks.clear();
        }
        if (!wanted || theirs) {
            Minute m = minutes.peekLast();
            if (m != null && m.end <= now) {
                minutes.removeLast();
                m = null;
            } // nobody was listening at its end
            if (m == null) {
                offset = utc;
                minutes.add(new Minute(now, boundary(now)));
            }
            seen = now;
        }
        wanted = true;
        sent = theirs = false;
        total = 0;
        out.clear();
    }

    synchronized void stop() {
        wanted = false;
        out.clear();
        steps.forget();
    }

    synchronized boolean wanted() {
        return wanted && !theirs;
    }

    /**
     * A type 3 value of the driver's own: true if it must not pass. Whoever delivers first after a
     * request keeps it until the next one.
     */
    synchronized boolean refuse(MetricData m) {
        if (!wanted || theirs)
            return false;
        if (sent || m.metricValue == null || !(m.metricValue.floatValue > 0))
            return true; // a 0 in between would make the next total count twice
        theirs = true;
        out.clear();
        return false;
    }

    // ---------------------------------------------------------------- live values
    /** The next full minute of the clock. */
    private long boundary(long t) {
        return Math.floorDiv(t + offset, MINUTE) * MINUTE + MINUTE - offset;
    }

    /**
     * Looks at the driver's values, changes nothing. @param now time since boot, ms @param utc UTC
     * minus that @return true if there is something to send
     */
    synchronized boolean heard(DataUpdate[] a, long now, long utc) {
        if (!wanted || theirs)
            return false;
        clock(now, utc);
        for (DataUpdate u : a) {
            MetricData m = u == null ? null : u.metricData;
            if (m == null || m.metricValue == null)
                continue;
            long t = m.elapsedTimeSinceBootNanos / 1000000;
            if (m.dataType == STEPS)
                step(t, m.metricValue.intValue);
            else if (m.dataType == HEART)
                heart(t, m.metricValue.floatValue, m.accuracy);
        }
        ready(now);
        return !out.isEmpty();
    }

    /**
     * Lays out the minutes up to now. As on the chip one ends with the clock's minute, or after 60
     * s if the clock was set back.
     */
    private void clock(long now, long utc) {
        Minute m = minutes.getLast();
        if (Math.abs(utc - offset) > SET) {
            m.end = Math.max(seen, Math.min(m.end + offset - utc, m.start + MINUTE));
            offset = utc;
        }
        while (m.end <= now) minutes.add(m = new Minute(m.end, boundary(m.end)));
        seen = Math.max(seen, now);
    }

    private Minute at(long t) {
        for (Iterator<Minute> i = minutes.descendingIterator();
                i.hasNext();) { // nearly always the last one or two
            Minute m = i.next();
            if (t >= m.end)
                return null;
            if (t >= m.start)
                return m;
        }
        return null;
    }

    private void heart(long t, float x, int accuracy) {
        if (!(x >= 0 && x <= 255)
                || lastHeart >= 0 && Math.floorDiv(t, 1000L) <= Math.floorDiv(lastHeart, 1000L))
            return; // one value a second
        lastHeart = t;
        Minute m = R930Heart.confidence(accuracy) == 0 ? null : at(t);
        if (m != null) {
            m.sum += (int) x;
            m.count++;
        }
    }

    private void step(long t, int n) {
        int d = steps.since(t, n);
        if (d > 0)
            walks.add(new long[] {Math.max(steps.before, t - d * PACE), t, d});
        lastStep = Math.max(lastStep, t);
    }

    /**
     * One value of the accelerometer while R930Motion has it on, 8192 = 1 g. @param t time since
     * boot, ms
     */
    synchronized void moved(long t, int x, int y, int z) {
        if (!wanted || theirs || t <= lastMove)
            return;
        lastMove = t;
        if (t >= minutes.getLast().end)
            clock(t, offset);
        Minute m = at(t);
        if (m == null)
            return;
        int h = t < m.end - HALF ? 0 : 1;
        boolean first = m.n[h]++ == 0;
        for (int i = 0; i < 3; i++) {
            int c = Math.max(-24000, Math.min(24000, i == 0 ? x : i == 1 ? y : z));
            if (first || c < m.low[h][i])
                m.low[h][i] = c;
            if (first || c > m.high[h][i])
                m.high[h][i] = c;
        }
    }

    synchronized void sensing(boolean on) {
        sensing = on;
    }

    /**
     * Closes the minutes for which everything has arrived. Heart rate can be 10 minutes late, and
     * there is no word of a minute without steps.
     */
    private void ready(long now) {
        while (minutes.size() > 1) {
            Minute m = minutes.getFirst();
            if (now < m.end + LATE
                    && (lastHeart < m.end || lastStep < m.end || sensing && lastMove < m.end))
                return;
            minutes.removeFirst();
            int n = 0, r = 0;
            for (long[] w : walks) {
                int k = part(w, m.end) - part(w, m.start);
                n += k;
                if (w[1] - w[0] < RUNNING * w[2])
                    r += k;
            }
            while (!walks.isEmpty() && walks.getFirst()[1] <= m.end) walks.removeFirst();
            int met = close(
                    m.count == 0 ? 0 : m.sum / m.count, n, r, 0, Math.max(m.range(0), m.range(1)));
            total += (float) met * resting / 100000f;
            sent = true;
            out.add(new Out(m.end, total));
        }
    }

    /** How many of the steps came before t. */
    private static int part(long[] w, long t) {
        return t <= w[0] ? 0 : t >= w[1] ? (int) w[2] : (int) ((t - w[0]) * w[2] / (w[1] - w[0]));
    }

    synchronized List<Out> take() {
        List<Out> r = new ArrayList<Out>(out);
        out.clear();
        return r;
    }

    // ---------------------------------------------------------------- the chip's arithmetic, whole
    // numbers
    /**
     * One minute's MET * 10. @param heart mean of the minute, 0 none @param n steps @param r
     * running steps @param arm movement count of the arm @param range stillness 0-15
     */
    int close(int heart, int n, int r, int arm, int range) {
        n &= 65535;
        r &= 65535;
        heart &= 255;
        int s = n == 0    ? 10
                : n <= 68 ? 24 + (n * 318 >>> 10)
                          : 10 + (n * (gait == 0 ? 578 : 680) >>> 10);
        s = Math.min(s, 254);
        gait = (n == 0 ? 0 : 100 * r / n * 6585 - 421440) + n * 5045 - 811940 >= 1 ? 1 : 0;
        int mm = n * (gait == 1 ? RUN_MM : WALK_MM);
        if (mm > 390048)
            s = 254;
        else if (mm >= 50001)
            s = Math.max(s, mm / 1434 - 18 & 255);
        int v = s;
        if (heart != 0) {
            int low = rest < 37 ? 30 : Math.min(120, rest * 83 / 100), d = heart - low,
                h = 10 + (int) ((heart(heart) * 100000L & 0xffffffffL) / resting >> 8);
            s = Math.max(10, s);
            if (n <= 4 && d < 50 || d <= 22)
                v = (90 * s + 10 * h) / 100;
            else if (d <= 79) {
                int k = (80 * d - 1840) / 57;
                v = ((90 - k) * s + (10 + k) * h) / 100;
            } else
                v = (10 * s + 90 * h) / 100;
            v = range < STILL ? 10 : Math.max(10, Math.min(254, v));
        }
        if (n != 0 ? gait == 1 : arm > 50) {
            if ((v & 1) == 0)
                v = v == 254 ? 253 : v | 1;
        } else
            v &= ~1; // the last bit says "active"
        return v;
    }

    /** The chip's energy from heart rate alone, its own unit. */
    private int heart(int x) {
        int d = x - rest * 83 / 100, p = Math.max(0, d);
        int v = 1523 * p + 59 * age + (female ? -15360 : 6144);
        v = d < 23 ? v / 23 * p / 418 : (int) ((v & 0xffffffffL) / 418);
        v = (v & 0x8000) != 0 ? 0 : v & 0x7fff;
        return (short) (((mass << 7) + 5) / 10 >> 7) * v / 10 & 65535;
    }
}

// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import com.google.android.clockwork.healthservices.types.DataUpdate;
import com.google.android.clockwork.healthservices.types.MetricData;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * R930: Active Zone Minutes (65537) and cardio load (65545), which the Pixel's health chip works
 * out from the live heart rate and Samsung's does not (HANDOFF 34.22). Same rules as the chip's
 * algo_zone_minutes_60s_update and CardioLoadAlgorithm. The chip also wants to see movement:
 * R930Move works it out as the chip does (HANDOFF 34.23); where it was not measured, steps decide.
 * Keeps Fitbit's settings and the day's load over a restart, and leaves the body profile in a file
 * for the recorder, which passes it to Samsung's chip (Samsung's driver drops it).
 */
final class R930Day {
    static final int STEPS = 1, HEART = R930Heart.LIVE, ZONES = 65537, LOAD = 65545;
    static final long MINUTE = 60000L,
                      HALF = 51200L; // the chip judges the last 102.4 s of movement every 51.2 s
    static final long PATIENCE = 5 * MINUTE; // the step counter is silent while there are no steps
    static final long LATE = 12 * MINUTE; // with the screen off the chip collects heart rate for up
                                          // to 10 minutes (HANDOFF 35.17)
    static final int MOVING = 90, STEPPED = 30, QUIET = 2, ENOUGH = 30;
    static File sDir = R930Auto.sDir;
    static final R930Day live = new R930Day();

    /** One finished minute's message. */
    static final class Out {
        final int type;
        final byte[] message;
        final long at;
        Out(int t, byte[] m, long a) {
            type = t;
            message = m;
            at = a;
        }
    }

    // ---- settings; the values are the chip's own defaults
    int fat = 108, cardio = 137, peak = 173, rest = 60, age = 35;
    boolean male, loaded;
    // ---- the day
    String day = "";
    double total;
    final List<Out> out = new ArrayList<Out>();
    boolean dirty;

    float max() {
        return 206f - 0.64f * age;
    }

    // ---------------------------------------------------------------- settings
    /** Fitbit's settings for the chip: 1 zone limits, 3 resting heart rate. */
    synchronized boolean configure(int id, byte[] b) {
        load();
        long[] f = fields(b);
        if (f == null)
            return false;
        if (id == 1) {
            int a = (int) f[1] & 255, c = (int) f[2] & 255, p = (int) f[3] & 255;
            if (a == 0 || c <= a || p <= c)
                return false;
            dirty |= a != fat || c != cardio || p != peak;
            fat = a;
            cardio = c;
            peak = p;
        } else if (id == 3) {
            int r = (int) f[1];
            if (r <= 0 || r >= max())
                return false;
            dirty |= r != rest;
            rest = r;
        } else
            return false;
        return true;
    }

    /** Google's sex numbers: 0 male, 1 female, 2 not given. */
    synchronized boolean profile(float cm, float kg, int years, int sex) {
        load();
        if (!(cm >= 50 && cm <= 250 && kg >= 20 && kg <= 255 && years > 0 && years <= 120))
            return false;
        dirty |= years != age || male != (sex == 0);
        age = years;
        male = sex == 0;
        byte[] p = {
                (byte) Math.round(cm), (byte) Math.round(kg), (byte) years, (byte) (male ? 1 : 2)};
        try {
            File f = new File(sDir, "profile");
            if (!f.isFile() || !Arrays.equals(p, Files.readAllBytes(f.toPath())))
                write(f, p);
        } catch (Throwable t) {
            return false;
        }
        return true;
    }

    /** The varint fields 1-3 of a message, or null if it is none. */
    static long[] fields(byte[] b) {
        long[] f = new long[4];
        for (int o = 0; b != null && o < b.length;) {
            int tag = b[o++], s = 0;
            long v = 0;
            if (tag <= 0 || (tag & 7) != 0)
                return null;
            while (true) {
                if (o == b.length || s > 63)
                    return null;
                v |= (long) (b[o] & 127) << s;
                s += 7;
                if (b[o++] >= 0)
                    break;
            }
            if (tag >> 3 < 4)
                f[tag >> 3] = v;
        }
        return b == null ? null : f;
    }

    static void write(File f, byte[] b) throws java.io.IOException {
        f.getParentFile().mkdirs();
        File n = new File(f.getPath() + ".new");
        Files.write(n.toPath(), b);
        Files.move(n.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
    }

    void load() {
        if (loaded)
            return;
        loaded = true;
        try {
            File f = new File(sDir, "day.txt");
            if (!f.isFile())
                return;
            String[] s = new String(Files.readAllBytes(f.toPath()), "UTF-8").trim().split(" ");
            if (s.length != 8)
                return;
            int[] v = new int[6];
            for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(s[i]);
            double t = Double.parseDouble(s[7]);
            if (!(v[0] > 0 && v[1] > v[0] && v[2] > v[1] && v[2] < 256 && v[4] > 0 && v[4] <= 120
                        && v[3] > 0 && v[3] < 206 - 0.64 * v[4] && t >= 0 && t < 1e6))
                return;
            fat = v[0];
            cardio = v[1];
            peak = v[2];
            rest = v[3];
            age = v[4];
            male = v[5] == 1;
            day = s[6];
            total = t;
        } catch (Throwable t) { /* the chip's defaults */
        }
    }

    synchronized void save() {
        if (!dirty)
            return;
        dirty = false;
        try {
            write(new File(sDir, "day.txt"),
                    (fat + " " + cardio + " " + peak + " " + rest + " " + age + " " + (male ? 1 : 0)
                            + " " + (day.isEmpty() ? "-" : day) + " " + total)
                            .getBytes("UTF-8"));
        } catch (Throwable t) {
            android.util.Log.e(R930Spo2.TAG, "day", t);
        }
    }

    // ---------------------------------------------------------------- live values
    private long offset, lastHeart = -1, lastStep = -1, lastMove = -1, minute = -1;
    private boolean known;
    private int sum, count, contact; // of the open minute
    private final float[] beat = new float[60]; // its seconds, 0 = no value
    private float held; // last value before it
    private final R930Steps counter = new R930Steps();
    private final List<long[]> steps = new ArrayList<long[]>(); // from, to, number
    private final List<long[]> moves = new ArrayList<long[]>(); // time, strength
    private boolean sensing, want;
    private int low;
    private final List<float[]> wait = new ArrayList<float[]>();
    private final List<Long> waitAt = new ArrayList<Long>();

    /**
     * Looks at the driver's values, changes nothing. @param utc UTC minus time since boot, ms
     * @return true if there is something to send
     */
    synchronized boolean heard(DataUpdate[] a, long utc) {
        load();
        if (known && Math.abs(utc - offset) > 2000) {
            minute = -1;
            lastHeart = lastStep = lastMove = -1;
            steps.clear();
            moves.clear();
            wait.clear();
            waitAt.clear();
            clear();
            known = false;
        } // the clock was set
        if (!known) {
            offset = utc;
            known = true;
        }
        for (DataUpdate u : a) {
            MetricData m = u == null ? null : u.metricData;
            if (m == null || m.metricValue == null || m.dataType != HEART && m.dataType != STEPS)
                continue;
            long t = m.elapsedTimeSinceBootNanos / 1000000 + offset;
            if (m.dataType == STEPS)
                step(t,
                        counter.since(
                                m.elapsedTimeSinceBootNanos / 1000000, m.metricValue.intValue));
            else
                heart(t, m.metricValue.floatValue, m.accuracy);
        }
        ready();
        return !out.isEmpty();
    }

    /** One result of R930Move. @param ms time since boot */
    synchronized void motion(long ms, int strength) {
        if (!known || ms + offset <= lastMove)
            return;
        lastMove = ms + offset;
        moves.add(new long[] {lastMove, strength});
        while (moves.get(0)[0] < lastMove - 4 * PATIENCE) moves.remove(0);
        if (lastMove - lastHeart * 1000 > LATE)
            want = false; // no heart rate any more
        ready();
    }

    synchronized void sensing(boolean on) {
        sensing = on;
    }

    /** Steps were requested. */
    synchronized void counting(long now) {
        counter.started(now);
    }

    /** Nobody listens to the steps: their total goes on without us. */
    synchronized void deaf() {
        counter.forget();
    }

    /** True while the accelerometer is needed: below, load is 0 and there are no zone minutes. */
    synchronized boolean want() {
        return want;
    }

    private void need(float x) {
        float r = reserve(x, rest, max());
        if (r >= 0.25f || x >= fat - 5) {
            want = true;
            low = 0;
        } else if (r < 0.2f && x < fat - 10 && ++low >= 180)
            want = false;
    }

    /** @param n steps since the last value */
    void step(long t, int n) {
        if (n < 0 || lastStep >= 0 && t <= lastStep)
            return; // the same value may come for two listeners
        long from = lastStep < 0 || t - lastStep > PATIENCE
                ? t - Math.min(PATIENCE, Math.max(1000L, n * 1000L))
                : lastStep;
        lastStep = t;
        if (n > 0)
            steps.add(new long[] {from, t, n});
        while (!steps.isEmpty() && steps.get(0)[1] < t - 4 * PATIENCE) steps.remove(0);
    }

    void heart(long t, float x, int accuracy) {
        long s = Math.floorDiv(t, 1000L);
        if (!(x >= 0 && x <= 255) || s <= lastHeart)
            return; // one value a second
        lastHeart = s;
        need(accuracy == 1 ? 0 : x);
        long m = Math.floorDiv(s, 60L);
        if (minute >= 0 && m != minute)
            close();
        if (minute >= 0 && m > minute + 1) {
            held = 0;
            wait.add(null);
            waitAt.add(m * MINUTE);
        } // minutes without any value: the sensor was off
        minute = m;
        if (R930Heart.confidence(accuracy) != 0) {
            sum += (int) x;
            count++;
        }
        if (x > 0 && accuracy != 1) {
            beat[(int) (s - m * 60)] = x;
            contact++;
        }
    }

    private void clear() {
        sum = count = contact = 0;
        Arrays.fill(beat, 0);
    }

    /** The end of a minute. */
    private void close() {
        long end = (minute + 1) * MINUTE;
        int z = zone(sum, count, fat, cardio, peak);
        if (z > 0 && !sensing) {
            out.add(new Out(ZONES, zones(z), end - 1000));
            z = 0;
        }
        wait.add(contact == 0 && z == 0 ? null : new float[] {contact == 0 ? -1 : average(), z});
        waitAt.add(end);
        if (contact == 0)
            held = 0;
        clear();
    }

    /** 0-3. As on the chip: whole numbers, and at least 30 values that are not doubtful. */
    static int zone(int sum, int count, int fat, int cardio, int peak) {
        if (count < ENOUGH)
            return 0;
        int v = sum / count;
        return v >= peak ? 3 : v >= cardio ? 2 : v >= fat ? 1 : 0;
    }

    /**
     * Fitbit's message: minutes earned in all, in fat burn, cardio and peak; the two higher zones
     * count double.
     */
    static byte[] zones(int z) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int v = z == 1 ? 1 : 2;
        o.write(1 << 3);
        o.write(v);
        for (int i = 1; i <= 3; i++) {
            o.write(i + 1 << 3);
            o.write(i == z ? v : 0);
        }
        return o.toByteArray();
    }

    /** Mean of the 60 seconds, each with the last value known by then. */
    private float average() {
        float h = held, s = 0;
        for (int i = 0; h == 0 && i < 60; i++) h = beat[i];
        for (int i = 0; i < 60; i++) {
            if (beat[i] > 0)
                h = beat[i];
            s += h;
        }
        held = h;
        return s / 60;
    }

    // ---------------------------------------------------------------- cardio load
    private int state, quiet;
    private int strength;
    private boolean measured;
    private long window = -1;
    private float before;

    /** Minutes for which the movement is known, too. */
    private void ready() {
        while (!wait.isEmpty()) {
            long end = waitAt.get(0);
            if (lastMove < end && (sensing || lastStep < end)
                    && lastHeart * 1000 < end + (sensing ? PATIENCE : LATE))
                return; // steps may come after the heart rate they belong to
            waitAt.remove(0);
            float[] v = wait.remove(0);
            if (v == null) {
                state = 0;
                quiet = 0;
                strength = 0;
                measured = false;
                before = 0;
                window = end / HALF;
                continue;
            }
            float x = v[0];
            if (state == 0) {
                state = 1;
                if (window < 0)
                    window = (end - MINUTE) / HALF;
            }
            for (; (window + 1) * HALF <= end; window++) {
                judge((window + 1) * HALF);
                quiet = strength >= MOVING ? 0 : quiet + 1;
                update(before); // the chip only knows the last minute's heart rate at this point
            }
            if (v[1] > 0 && !(measured && strength == 0))
                out.add(new Out(ZONES, zones((int) v[1]),
                        end - 1000)); // the chip: none if the watch lies still
            if (x < 0) {
                state = 0;
                quiet = 0;
                strength = 0;
                measured = false;
                before = 0;
                continue;
            }
            update(before = x);
            double l = state == 2 ? load(x, rest, max(), male) : 0;
            if (l == 0)
                continue;
            String d = Instant.ofEpochMilli(end - MINUTE)
                               .atZone(ZoneId.systemDefault())
                               .toLocalDate()
                               .toString();
            if (!d.equals(day)) {
                day = d;
                total = 0;
            }
            total += l;
            dirty = true;
            out.add(new Out(LOAD,
                    ByteBuffer.allocate(10)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .put((byte) 13)
                            .putFloat((float) l)
                            .put((byte) 21)
                            .putFloat((float) total)
                            .array(),
                    end - 1000));
        }
    }

    /** Strength 90 = 0.08 g on average over the window, about 15 s of walking: 30 steps. */
    private void judge(long t) {
        measured = false;
        for (long[] m : moves)
            if (m[0] > t - HALF && m[0] <= t) {
                strength = (int) m[1];
                measured = true;
            }
        if (!measured)
            strength = moved(t - 2 * HALF, t) >= STEPPED ? 255 : 0;
    }

    double moved(long from, long to) {
        double n = 0;
        for (long[] s : steps) {
            long a = Math.max(from, s[0]), b = Math.min(to, s[1]);
            if (b > a)
                n += (double) s[2] * (b - a) / (s[1] - s[0]);
        }
        return n + 1e-6;
    }

    private void update(float x) {
        boolean active = strength >= MOVING || reserve(x, rest, max()) > 0.6f;
        state = state == 1 ? active ? 2 : 1 : active || quiet < QUIET ? 2 : 1;
    }

    static float reserve(float x, float rest, float max) {
        return Math.max(0, (Math.min(x, max) - rest) / (max - rest));
    }

    static double load(float x, float rest, float max, boolean male) {
        if (x < rest)
            return 0;
        float r = reserve(x, rest, max), f = r >= 0.4f ? 0.64f : r >= 0.3f ? 0.431304f : 0;
        return Math.round(r * f * (float) Math.exp(r * (male ? 1.92f : 1.67f)) * 100) / 100.0;
    }

    synchronized List<Out> take() {
        List<Out> r = new ArrayList<Out>(out);
        out.clear();
        return r;
    }
}

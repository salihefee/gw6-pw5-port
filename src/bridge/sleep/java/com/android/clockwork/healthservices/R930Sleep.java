// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * R930: Samsung's sleep packets (type 31, five minutes each) as Fitbit's sleep records
 * (HANDOFF 34.16). The heartbeats are real values; the movement levels are estimated from Samsung's
 * minute values, because the raw acceleration is not in the packets.
 */
public final class R930Sleep {
    static final int PACKET = 3708, MINUTES = 5, SLOTS = 177;
    static final int LEVEL_REC = 4, LEVEL_PROTO = 264, BEAT_REC = 5, BEAT_PROTO = 275;
    static final double PER_MS2 = 0.10204081237316132 * 8192,
                        G = 9.80665; // the Pixel's counts per m/s2
    static final int[] LEVELS = {1080, 1320, 1560, 1800, 2440, 3240, 4040, 6040, 8040, 16040, 24040,
            32040, 40040, 48040, 64040};
    static final int[] WEIGHTS = {10, 15, 85, 31, 28, 15, 10};
    static final double[] RANGE = {438, 2.5, 3.75, 2, 200, 1000, 1};

    /**
     * One minute: end (ms), shake (m/s2), kurtosis, activity (sum of m/s2), tilt (variance, rad2),
     * number of beats.
     */
    static final class Minute {
        long end;
        double shake, kurt, act, tilt;
        int beats, level, count, wake;
        boolean moved;
    }

    public final List<Minute> minutes = new ArrayList<Minute>();
    /**
     * Time (ms; until finish() on the chip's clock), interval (0 = unknown, -1 = start of a run).
     */
    private final List<long[]> beats = new ArrayList<long[]>();
    private long lastEnd;
    private int run, packets; // first beat of the run, packets in it
    private long elapsed, chipFirst, wallFirst;
    public int dropped, runs;

    /** @param end time of the packet in UTC ms @return false if it is not such a packet */
    public boolean add(byte[] p, long end) {
        if (p.length < PACKET || p[2] != 39 || p[7] < 1 || p[7] > MINUTES || end <= lastEnd)
            return false;
        int n = p[7];
        long len = lastEnd > 0 && end - lastEnd < n * 60000L + 10000 ? (end - lastEnd) / n : 60000;
        long start = end - len * n;
        if (lastEnd == 0 || start > lastEnd + 5) {
            finish();
            beats.add(new long[] {0, -1});
            runs++;
            run = beats.size();
        }
        for (int m = 0; m < n; m++) {
            Minute x = new Minute();
            x.end = start + len * (m + 1);
            int a = 8 + 32 * m;
            x.shake = value(p, a, 1);
            x.kurt = value(p, a, 4);
            x.act = value(p, a, 5);
            x.tilt = value(p, a, 6);
            for (int j = 0, o = 168 + 4 * SLOTS * m; j < SLOTS; j++, o += 4) {
                int step = p[o + 1] & 255, rr = (short) (p[o + 2] & 255 | p[o + 3] << 8);
                if (p[o] == 0 && step == 0 && rr == 0)
                    break;
                if (step == 255 && rr < 0) {
                    elapsed += 10200;
                    continue;
                }
                int d = step * 40; // the chip looks every 40 ms
                elapsed += d;
                beats.add(new long[] {
                        elapsed, rr >= 300 && rr < 2300 && Math.abs(rr - d) <= 60 ? rr : 0});
                x.beats++;
            }
            minutes.add(x);
        }
        if (packets++ == 0) {
            chipFirst = elapsed;
            wallFirst = end;
        }
        lastEnd = end;
        return true;
    }

    /**
     * Moves the beats of the run to UTC. The chip's clock is about 0.5 % slow, so the time is
     * stretched between first and last packet.
     */
    private void finish() {
        if (packets == 0)
            return;
        double f = packets > 2 && elapsed > chipFirst
                ? (double) (lastEnd - wallFirst) / (elapsed - chipFirst)
                : 1;
        if (f < 0.98 || f > 1.02)
            f = 1;
        long before = -1;
        for (int i = run; i < beats.size(); i++) {
            long[] b = beats.get(i);
            long t = wallFirst + Math.round((b[0] - chipFirst) * f);
            if (b[1] > 0) {
                b[1] = Math.round(b[1] * f);
                if (before >= 0 && Math.abs(before + b[1] - t) <= 150)
                    t = before + b[1]; // within the 40 ms steps: join exactly
            }
            b[0] = before = Math.max(t, before);
        }
        packets = 0;
        elapsed = 0;
    }

    static double value(byte[] p, int o, int k) {
        o += 4 * k;
        return ((p[o] & 255) | (p[o + 1] & 255) << 8) / 65535.0 * RANGE[k];
    }

    /**
     * Beats for the packer: {time, 1 = first beat after a pause}. An interval more than 30 % off
     * its neighbours' median counts as unknown. After a pause the first beats are left out until it
     * is 1024 ms long, because the packer would take less for an interval.
     */
    List<long[]> calls() {
        finish();
        List<long[]> out = new ArrayList<long[]>();
        int n = beats.size();
        long before = -1;
        dropped = 0;
        for (int i = 0; i < n; i++) {
            long t = beats.get(i)[0];
            int rr = (int) beats.get(i)[1];
            if (rr <= 0) {
                if (rr == 0)
                    dropped++;
                continue;
            }
            int[] v = new int[11];
            int c = 0;
            for (int j = Math.max(0, i - 5); j <= Math.min(n - 1, i + 5); j++)
                if (beats.get(j)[1] > 0)
                    v[c++] = (int) beats.get(j)[1];
            Arrays.sort(v, 0, c);
            boolean joined = before == t - rr;
            if (Math.abs(rr - v[c / 2]) * 10 > v[c / 2] * 3
                    || !joined && before >= 0 && t - rr - before < 1024) {
                dropped++;
                continue;
            }
            if (!joined)
                out.add(new long[] {t - rr, 1});
            out.add(new long[] {t, 0});
            before = t;
        }
        return out;
    }

    /** Heartbeats as 244 byte records. */
    public List<byte[]> beatRecords() {
        R930SleepBeats w = new R930SleepBeats();
        for (long[] c : calls()) w.add(c[0], c[1] != 0);
        w.finish();
        return w.blocks;
    }

    /**
     * Fills in level (0-15, size of the movement in 30 s) and wake (1-3, or 5-7 with a changed arm
     * position).
     */
    void rate() {
        int n = minutes.size();
        double[] tilt = new double[n], act = new double[n];
        int c = 0;
        for (Minute x : minutes)
            if (x.act > 0) {
                tilt[c] = x.tilt;
                act[c++] = x.act;
            }
        Arrays.sort(tilt, 0, c);
        Arrays.sort(act, 0, c);
        double restTilt = c > 0 ? 2 * tilt[c / 2] : 0, restAct = c > 0 ? act[c / 2] : 0;
        for (Minute x : minutes) {
            double turn = Math.sqrt(Math.max(0, x.tilt - restTilt)); // rad
            double peak = 0.5 * x.shake
                    * Math.sqrt(Math.sqrt(
                            600 * Math.max(3, x.kurt))); // m/s2; 3.3 sigma for plain noise
            x.level = level((6 * peak + 2 * 2 * Math.min(turn, 1) * G) * PER_MS2);
            // share of the minute with movement: between a lower (single jerk) and an upper
            // estimate (slow decay after a turn)
            double lo = Math.min(1, 3 / Math.max(3, x.kurt)),
                   r = Math.max(0, x.act - restAct) / 600 / (1.38 * Math.max(x.shake, 0.02));
            double part = Math.sqrt(lo * Math.min(1, r * r));
            double size = part > 0 ? x.shake / Math.sqrt(part) * 1024 / G
                                   : 0; // the chip counts from 5, at most 15
            x.count = size < 5
                    ? 0
                    : (int) (0.58 * 1200 * part
                              * Math.min(15, size)); // 0.58: from the simulation (test/motion.py)
            x.moved = turn * G * 2 * 1024 / 29.25 / 9.81 >= 10;
        }
        for (int i = 0; i < n; i++) {
            long s = 0; // the chip's order: weight 0 = six minutes ago ... weight 6 = this minute;
                        // written with this minute
            for (int k = 0; k < 7; k++)
                if (i - 6 + k >= 0)
                    s += (long) WEIGHTS[k] * minutes.get(i - 6 + k).count;
            minutes.get(i).wake = (s < 300000 ? 1
                                                  : s <= 799999 ? 2
                                                                : 3)
                    + (minutes.get(i).moved ? 4 : 0);
        }
    }

    static int level(double range) {
        for (int i = 0; i < LEVELS.length; i++)
            if (range < LEVELS[i])
                return i;
        return 15;
    }

    /**
     * Movement as 14 byte records of five minutes on full five minutes; only for times that a
     * packet covers completely.
     */
    public List<byte[]> levelRecords() {
        rate();
        List<byte[]> out = new ArrayList<byte[]>();
        if (minutes.isEmpty())
            return out;
        long from = (minutes.get(0).end - 60000 + 299999) / 300000 * 300000;
        for (long t = from; t + 300000 <= lastEnd; t += 300000) {
            byte[] b = new byte[14];
            le(b, 0, t / 1000, 4);
            boolean whole = true;
            for (int i = 0; i < 10 && whole; i++) {
                Minute x = at(t + i * 30000L + 15000);
                if (x == null) {
                    whole = false;
                    break;
                }
                b[4 + i] = (byte) ((x.beats > 0 ? 1 : 0) | x.level << 1
                        | (i % 2 == 1 ? x.wake << 5 : 0));
            }
            if (whole)
                out.add(b);
        }
        return out;
    }

    private Minute at(long t) {
        for (Minute x : minutes)
            if (t < x.end)
                return t >= x.end - 62000 ? x : null;
        return null;
    }

    public byte[] levelMessage() {
        return message(LEVEL_PROTO, LEVEL_REC, levelRecords());
    }
    public byte[] beatMessage() {
        return message(BEAT_PROTO, BEAT_REC, beatRecords());
    }

    /** Fitbit's container (protobuf SiteData), as in R930Spo2Night. */
    static byte[] message(int proto, int type, List<byte[]> records) {
        if (records.isEmpty())
            return new byte[0];
        ByteArrayOutputStream p = new ByteArrayOutputStream(), s = new ByteArrayOutputStream(),
                              o = new ByteArrayOutputStream();
        for (byte[] r : records) p.write(r, 0, r.length);
        int[] f = {proto, type, records.get(0).length, records.size(), p.size()};
        for (int i = 0; i < f.length; i++) {
            s.write(i + 1 << 3);
            varint(s, f[i]);
        }
        s.write(6 << 3 | 2);
        varint(s, p.size());
        s.write(p.toByteArray(), 0, p.size());
        o.write(1 << 3 | 2);
        varint(o, s.size());
        o.write(s.toByteArray(), 0, s.size());
        return o.toByteArray();
    }

    static void le(byte[] b, int o, long v, int n) {
        for (int i = 0; i < n; i++) b[o + i] = (byte) (v >> (8 * i));
    }

    static void varint(ByteArrayOutputStream o, int v) {
        while ((v & ~0x7f) != 0) {
            o.write(v & 0x7f | 0x80);
            v >>>= 7;
        }
        o.write(v);
    }
}

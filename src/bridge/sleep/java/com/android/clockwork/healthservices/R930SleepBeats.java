// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * R930: packs heartbeats like the Pixel's sensor chip (its "rr_packetizer", HANDOFF 34.16): blocks
 * of 244 bytes = u32 UTC seconds
 *  + 240 bytes of segments. A segment: count, mean/8, start (first: (ms+4)/8; later: 15 s steps,
 * one or two bytes), then 6-bit values from the top bit: 0..47 = difference to the mean, 48..63 +
 * one more value = a pause of 0..15 s in 16 ms steps.
 */
public final class R930SleepBeats {
    static final int SIZE = 244, BODY = 240, MAX_SEGMENT = 60, LONGEST = 1950, MAX_STEPS = 32767;
    static final short[] TABLE = {-800, -520, -420, -368, -322, -288, -257, -228, -200, -173, -156,
            -140, -127, -116, -105, -94, -83, -72, -61, -50, -40, -30, -20, -10, 0, 10, 20, 30, 40,
            50, 61, 72, 83, 94, 105, 116, 127, 140, 156, 173, 200, 228, 257, 288, 322, 368, 420,
            520, 800};

    public final List<byte[]> blocks = new ArrayList<byte[]>();
    private byte[] block;
    private int at, segments, limit, used, count, beats, sum, mean, steps;
    private long first, base, last;
    private final int[] val = new int[80];
    private final boolean[] isBeat = new boolean[80];

    /**
     * One beat at time t (ms); a pause (start = true) says only that a beat was there, its
     * interval is unknown.
     */
    public void add(long t, boolean start) {
        if (block == null) {
            open(t);
            return;
        }
        long d = t - last;
        if (d < 0)
            throw new IllegalArgumentException("time goes back");
        if (start ? d < 1024
                  : d <= LONGEST) { // also a pause below 1024 ms: the chip packs it as an interval
            if (used + 6 >= limit)
                next(t);
            else {
                put((int) d, true);
                beats++;
                sum += (int) d;
            }
        } else if (d >> 10 > 15 || used + 12 >= limit)
            next(t);
        else {
            put((int) (d >> 10) | 0x30, false);
            put((int) (d & 0x3ff) >> 4, false);
        }
        last = t;
    }

    public void finish() {
        if (block != null) {
            close();
            emit();
        }
    }

    private void put(int v, boolean beat) {
        val[count] = v;
        isBeat[count++] = beat;
        used += 6;
    }

    private void open(long t) {
        block = new byte[SIZE];
        at = 4;
        segments = 0;
        first = base = last = t;
        steps = (int) (t % 1000 + 4) >> 3;
        limit = MAX_SEGMENT * 8;
        used = 24;
        R930Sleep.le(block, 0, t / 1000, 4);
    }

    private void emit() {
        blocks.add(block);
        block = null;
    }

    /** Writes the segment into the block. */
    private void close() {
        if (beats > 0)
            mean = (sum + beats / 2) / beats + 4 >> 3;
        block[at++] = (byte) count;
        block[at++] = (byte) mean;
        if (segments > 0 && steps > 127)
            block[at++] = (byte) (steps >> 8 | 0x80);
        block[at++] = (byte) steps;
        int bits = 0, n = 0;
        for (int i = 0; i < count; i++) {
            int v = isBeat[i] ? symbol(mean * 8 - val[i]) : val[i];
            bits = bits << 6 | v;
            n += 6;
            if (n >= 8) {
                n -= 8;
                block[at++] = (byte) (bits >> n);
                bits &= (1 << n) - 1;
            }
        }
        if (n > 0)
            block[at++] = (byte) (bits << 8 - n);
        segments++;
    }

    /**
     * The beat that no longer fits starts a new segment; its own interval is lost, as on the
     * Pixel.
     */
    private void next(long t) {
        close();
        count = beats = sum = 0;
        int left = SIZE - at;
        long whole = base - base % 1000;
        if (left <= 5 || t - whole > 15000L * MAX_STEPS + 14999) {
            emit();
            mean = 0;
            open(t);
            return;
        }
        limit = Math.min(MAX_SEGMENT, left) * 8;
        mean = 0;
        steps = (int) ((t - whole) / 15000);
        used = steps > 127 ? 32 : 24;
        base += 15000L * steps;
        int off = (int) (t - whole - 15000L * steps);
        put(off >> 10 | 0x30, false);
        put(off >> 4 & 0x3f, false);
    }

    static int symbol(int diff) {
        for (int k = 0; k < 48; k++)
            if (diff <= TABLE[k + 1])
                return k;
        return 0;
    }

    /** Back to times (ms) and intervals (0 = after a pause), for checks: rows {time, interval}. */
    public static List<long[]> read(byte[] b) {
        List<long[]> out = new ArrayList<long[]>();
        long sec = (b[0] & 255) | (b[1] & 255) << 8 | (b[2] & 255) << 16 | (b[3] & 255L) << 24;
        long t = 0, base = sec * 1000;
        int at = 4;
        for (int s = 0; at + 3 <= SIZE; s++) {
            int n = b[at] & 255, m = (b[at + 1] & 255) * 8, x = b[at + 2] & 255;
            if (n == 0 && s > 0)
                break;
            at += 3;
            if (s == 0) {
                t = base + x * 8;
                out.add(new long[] {t, 0});
            } else {
                if (x > 127)
                    x = (x & 127) << 8 | b[at++] & 255;
                base += 15000L * x;
                t = base;
            }
            boolean fresh = s > 0;
            int bits = 0, have = 0, pause = -1;
            for (int i = 0; i < n; i++) {
                if (have < 6) {
                    bits = bits << 8 | b[at++] & 255;
                    have += 8;
                }
                have -= 6;
                int v = bits >> have;
                bits &= (1 << have) - 1;
                if (pause >= 0) {
                    t = (fresh ? base : t) + pause * 1024L + v * 16;
                    pause = -1;
                    fresh = false;
                    out.add(new long[] {t, 0});
                } else if (v >= 48)
                    pause = v - 48;
                else {
                    int rr = m - (TABLE[v] + TABLE[v + 1]) / 2;
                    t += rr;
                    out.add(new long[] {t, rr});
                }
            }
        }
        return out;
    }
}

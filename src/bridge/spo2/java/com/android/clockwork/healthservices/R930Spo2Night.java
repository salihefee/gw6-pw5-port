// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * R930: one night as Fitbit's records (type 65538: protobuf SiteData). Values from R930Spo2Calc;
 * the rules for valid minutes, average and bounds are those of the Pixel's sensor chip
 * (HANDOFF 34.13). Plain Java without Android.
 */
public final class R930Spo2Night {
    static final int MINUTE_REC = 7, SUMMARY_REC = 8, MINUTE_PROTO = 0x127, SUMMARY_PROTO = 0x128;
    static final int VALID = 50, SETTLE = 1500, EXTREMES = 20;
    static final int MIN_ASLEEP = 180, MIN_GOOD = 40, MIN_GOOD_90 = 30;

    public final int count;
    public final long[] time; // UTC seconds, start of the minute
    public final int[] value, confidence, coverage;
    public long start, end;
    public int average, lower, upper, good; // percent x 10
    /**
     * Long enough and with enough good minutes, by the rule of the Pixel's chip (Fitbit's is the
     * same, but rounds 89.5 up to 90).
     */
    public final boolean complete;

    /** @param c a finished calculation whose times are UTC seconds */
    public R930Spo2Night(R930Spo2Calc c) {
        count = c.minutes;
        time = c.minTime;
        value = c.mid;
        coverage = c.used;
        confidence = new int[count];
        int[] v = new int[count];
        int sum = 0;
        for (int i = 0; i < count; i++) {
            confidence[i] = value[i] > 0 ? (coverage[i] * 100 + 30) / 60
                                         : 0; // our own: share of the minute with a value
            if (valid(i) && time[i] - time[0] >= SETTLE) {
                v[good++] = value[i];
                sum += value[i];
            }
        }
        if (count > 0) {
            start = time[0];
            end = time[count - 1] + 60;
        }
        if (good > 0) {
            average = (sum * 20 + good) / (2 * good);
            Arrays.sort(v, 0, good);
            lower = good < EXTREMES ? average : Math.min(average, v[EXTREMES - 1] * 10);
            upper = good < EXTREMES ? average : Math.max(average, v[good - EXTREMES] * 10);
        }
        complete = count >= MIN_ASLEEP
                && (good >= MIN_GOOD || (good >= MIN_GOOD_90 && average >= 900));
    }

    public boolean valid(int i) {
        return confidence[i] >= VALID;
    }

    /** Minutes from..to-1 as one message. */
    public byte[] minutes(int from, int to) {
        byte[] b = new byte[7 * (to - from)];
        for (int i = from, o = 0; i < to; i++, o += 7) {
            le(b, o, time[i], 4);
            int v = value[i] > 0 ? (Math.min(Math.max(value[i], 50), 100) - 50) * 10 : 0;
            le(b, o + 4, v | confidence[i] << 9, 2);
            b[o + 6] = (byte) ((valid(i) ? 1 : 0) | coverage[i] << 2);
        }
        return site(MINUTE_PROTO, MINUTE_REC, 7, to - from, b);
    }

    /**
     * The four perfusion values stay 0, and an incomplete night says 0 good minutes, both as on
     * the Pixel.
     */
    public byte[] summary() {
        byte[] b = new byte[26];
        le(b, 0, start, 4);
        le(b, 4, end, 4);
        le(b, 8, average, 2);
        le(b, 10, lower, 2);
        le(b, 12, upper, 2);
        le(b, 22, count, 2);
        le(b, 24, complete ? good : 0, 2);
        return site(SUMMARY_PROTO, SUMMARY_REC, 26, 1, b);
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

    static byte[] site(int proto, int type, int size, int n, byte[] payload) {
        ByteArrayOutputStream s = new ByteArrayOutputStream(), o = new ByteArrayOutputStream();
        int[] f = {proto, type, size, n, payload.length};
        for (int i = 0; i < f.length; i++) {
            s.write((i + 1) << 3);
            varint(s, f[i]);
        }
        s.write(6 << 3 | 2);
        varint(s, payload.length);
        s.write(payload, 0, payload.length);
        o.write(1 << 3 | 2);
        varint(o, s.size());
        o.write(s.toByteArray(), 0, s.size());
        return o.toByteArray();
    }
}

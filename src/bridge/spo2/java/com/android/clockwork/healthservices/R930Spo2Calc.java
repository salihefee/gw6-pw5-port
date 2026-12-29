// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.util.Arrays;

/**
 * R930: night blood oxygen from the chip's seconds (type 36), the way Samsung Health does it on
 * the stock watch. Plain Java without Android, so the same code runs in the tests on the computer.
 * Not thread-safe; one object per night.
 */
public final class R930Spo2Calc {
    static final int CH = 4, LO = 70, HI = 100, BINS = 31, MAX = 86400, MINUTE = 60, MIN_SEG = 120,
                     SIDE = 5;
    static final float P95 = 0.95f;

    /** Per second: value 70-100, or 0. */
    public int[] sec;
    /**
     * Per minute: start time as given, 10th / 50th / 90th percentile (0 = no value) and number of
     * seconds with a value.
     */
    public long[] minTime;
    public int[] low, mid, high, used;
    public int seconds, minutes, ref, mean, lowCount;
    public float secCoverage, minCoverage, drops;

    static boolean ok(int v) {
        return v >= LO && v <= HI;
    }

    static int[] dist(int[] a, int from, int n) {
        int[] d = new int[BINS];
        for (int i = from; i < from + n; i++)
            if (ok(a[i]))
                d[a[i] - LO]++;
        return d;
    }

    static int sum(int[] d) {
        int s = 0;
        for (int x : d) s += x;
        return s;
    }

    static int percentile(int[] d, float p) {
        float total = (float) sum(d);
        int s = 0;
        for (int i = BINS - 1; i >= 0; i--) {
            s += d[i];
            if ((int) ((1.0f - p) * total) < s)
                return i + LO;
        }
        return 0;
    }

    /**
     * The chip marks where its light setting changed. Each stretch between two marks is moved so
     * that its 95th percentile is the night's.
     */
    void align(int[] a, int[] mark, int n, int longer) {
        int len = 0;
        for (int i = 1; i < n; i++) {
            len++;
            if (!((mark[i - 1] == 0 && mark[i] > 0) || i == n - 1))
                continue;
            if (longer < len) {
                int[] d = dist(a, i - len, len);
                if ((float) sum(d) / (float) len >= 0.1f) {
                    int move = ref - percentile(d, P95);
                    for (int k = i - len; k < i; k++)
                        if (a[k] > 0)
                            a[k] = Math.min(HI, a[k] + move);
                } else
                    Arrays.fill(a, i - len, i, 0);
            }
            len = 0;
        }
    }

    /** Drops of 3 points or more within 15 s, per hour. */
    static float drops(int[] a, int n) {
        int hold = 20, count = 0, windows = 0;
        for (int i = 15; i < n; i++) {
            if (hold > 0)
                hold--;
            int max = LO, min = HI, maxAt = 0, minAt = 0, have = 0;
            for (int k = 0; k < 15; k++) {
                int v = a[i - 15 + k];
                if (!ok(v))
                    continue;
                have++;
                if (v > max) {
                    max = v;
                    maxAt = k;
                }
                if (k > 0 && v < min) {
                    min = v;
                    minAt = k;
                }
            }
            if (have == 0)
                continue;
            windows++;
            if (max - min >= 3 && minAt < maxAt && hold == 0) {
                count++;
                hold = 20;
            }
        }
        return windows == 0 ? 0f : (float) count / (float) windows * 3600f;
    }

    /**
     * Removes implausible stretches below 90 (too short or too long, and too steep); returns the
     * seconds in the plausible ones.
     */
    static int below90(int[] a, int n) {
        int last = 0, len = 0, vals = 0, min = 0, total = 0;
        for (int i = 0; i < n; i++) {
            int v = a[i];
            if (v < 1) {
                len++;
                continue;
            }
            if (last > 0) {
                if (last >= 90 && v < 90) {
                    len = 1;
                    vals = 1;
                    min = v;
                } else if (last < 90 && v < 90) {
                    vals++;
                    len++;
                    if (v < min)
                        min = v;
                } else if (last < 90 && len > 0) {
                    if (len < 10 || len > 60) {
                        if ((float) (90 - min) / (float) len > 1.0f)
                            Arrays.fill(a, i - len, i, 0);
                    } else
                        total += vals;
                }
            }
            last = v;
        }
        return total;
    }

    /**
     * @param time one entry per second (any unit, only copied); @param raw four channel bytes per
     *         second. Returns false if there is nothing to calculate.
     */
    public boolean run(long[] time, byte[] raw, int count) {
        int n = seconds = Math.min(count, MAX);
        minutes = ref = mean = lowCount = 0;
        secCoverage = minCoverage = drops = 0f;
        sec = new int[Math.max(n, 0)];
        minTime = new long[0];
        low = mid = high = used = new int[0];
        if (n <= 0)
            return false;
        int[][] v = new int[CH][n], bad = new int[CH][n];
        int[] mark = new int[n];
        boolean[] live = new boolean[CH];
        for (int i = 0; i < n; i++)
            for (int c = 0; c < CH; c++) {
                int b = raw[i * CH + c] & 0xff, x = b & 31;
                mark[i] += b >> 7;
                bad[c][i] = (b & 0x3f) >> 5; // as in Samsung Health; this chip never sets it and
                                             // uses bit 6, with an empty value
                v[c][i] = x == 0 ? 0 : x + 69;
                if (x != 0)
                    live[c] = true;
            }
        // reference of the night: 95th percentile of the seconds in which the channels agree to
        // within 8
        int[] d = new int[BINS];
        for (int i = 0; i < n; i++) {
            int min = HI, max = LO;
            for (int c = 0; c < CH; c++)
                if (live[c] && v[c][i] > 0) {
                    min = Math.min(min, v[c][i]);
                    max = Math.max(max, v[c][i]);
                }
            if (Math.abs(max - min) < 8)
                for (int c = 0; c < CH; c++)
                    if (live[c])
                        d[Math.min(Math.max(v[c][i] - LO, 0), BINS - 1)]++;
        }
        ref = percentile(d, P95);
        if (!ok(ref))
            ref = 99;
        for (int c = 0; c < CH; c++)
            if (live[c]) {
                align(v[c], mark, n, MIN_SEG);
                for (int i = 1; i < n - 1; i++) {
                    if (v[c][i] > HI)
                        v[c][i] = HI;
                    if (v[c][i] > 0 && v[c][i] < LO)
                        v[c][i] = LO;
                }
            }
        // each second = mean of 11 seconds and all channels, if enough of them have a value
        for (int i = SIDE; i < n - SIDE; i++) {
            int total = 0, have = 0, s = 0;
            boolean good = false;
            for (int c = 0; c < CH; c++)
                if (live[c]) {
                    int t = 0, h = 0;
                    for (int k = i - SIDE; k <= i + SIDE; k++)
                        if (bad[c][k] == 0) {
                            t++;
                            if (v[c][k] > 0) {
                                h++;
                                s += v[c][k];
                            }
                        }
                    total += t;
                    have += h;
                    if (t == 2 * SIDE + 1 && (float) h / (float) t > 0.7f)
                        good = true;
                }
            if (total > 0 && ((float) have / (float) total >= 0.2f || good) && have > 0)
                sec[i] = (int) ((float) s / (float) have);
        }
        int have = 0;
        for (int x : sec)
            if (x > 0)
                have++;
        secCoverage = (float) have / (float) n * 100f;
        drops = drops(sec, n);
        if (drops < 15f)
            align(sec, mark, n, 0);
        lowCount = below90(sec, n);
        int m = 0;
        if (n > MINUTE)
            for (int i = 0; i < n - MINUTE; i += MINUTE) m++;
        minutes = m;
        minTime = new long[m];
        low = new int[m];
        mid = new int[m];
        high = new int[m];
        used = new int[m];
        int lowest = HI, withLow = 0, withMid = 0, s = 0;
        for (int k = 0; k < m; k++) {
            minTime[k] = time[k * MINUTE];
            int[] q = dist(sec, k * MINUTE, MINUTE);
            used[k] = sum(q);
            if (used[k] >= 11) {
                int h = percentile(q, 0.9f);
                if (h >= ref - 5) {
                    high[k] = h;
                    low[k] = percentile(q, 0.1f);
                    mid[k] = percentile(q, 0.5f);
                    if (low[k] > 0 && low[k] < 90)
                        lowCount++;
                }
            }
            if (low[k] > 0) {
                withLow++;
                lowest = Math.min(lowest, low[k]);
            }
            if (mid[k] > 0) {
                withMid++;
                s += mid[k];
            }
        }
        if (m > 0) {
            if (lowest >= 90)
                lowCount = 0;
            minCoverage = (float) withLow / (float) m * 100f;
        }
        if (withMid > 0)
            mean = s / withMid;
        return true;
    }
}

// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import com.google.android.clockwork.healthservices.types.DataUpdate;
import com.google.android.clockwork.healthservices.types.MetricData;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * R930: heart rate as Fitbit's upload records (type 3, 32 bytes), which the Pixel's health chip
 * makes next to the live values and Samsung's driver does not (HANDOFF 34.17). Same rules as the
 * chip's algo_generate_hrm_records with its normal unit of 1 s.
 */
public final class R930Heart {
    static final int LIVE = 20482, REC = 3, PROTO = 266, SIZE = 32, STEPS = 26;
    static final int FULL = 36, MOST = 360; // the chip delivers at 36 records
    static final long LATEST = 15 * 60000L; // or after this time, so that a restart loses little
    static final R930Heart live = new R930Heart();

    // ---- the chip's record writer
    private byte[] rec; // null = none open
    private int at, bpm, conf;
    private long time;
    public final List<byte[]> done = new ArrayList<byte[]>();

    /** One value: UTC seconds, beats per minute, confidence 0-3. */
    public void put(long t, int hr, int c) {
        while (true) {
            if (rec == null) {
                open(t, hr, c);
                return;
            }
            long d = t - time;
            int v = hr - bpm;
            if (d < 0 || d == 0 && v == 0 && c != conf) {
                pad();
                open(t, hr, c);
                return;
            }
            if (d > 3) { // filler: 3 s, no change
                time += 3;
                step(conf << 6 | 0x30);
                continue;
            }
            if (v == 0 && c == conf)
                return; // no change is written only every 3 s
            if (v < -8) {
                v = -8;
                d = 0;
            } else if (v > 7) {
                v = 7;
                d = 0;
            }
            bpm += v;
            conf = c;
            time += d;
            step(c << 6 | (int) d << 4 | v & 15);
            if (hr == bpm)
                return;
        }
    }

    private void open(long t, int hr, int c) {
        rec = new byte[SIZE];
        for (int i = 0; i < 4; i++) rec[i] = (byte) (t >> 8 * i);
        rec[4] = (byte) hr;
        rec[5] = (byte) c;
        at = 0;
        time = t;
        bpm = hr;
        conf = c;
    }

    private void step(int b) {
        rec[6 + at] = (byte) b;
        if (++at == STEPS)
            pad();
    }

    /** Hands over the open record; the rest of it stays zero. */
    public void pad() {
        if (rec != null) {
            done.add(rec);
            rec = null;
        }
    }

    /** Fitbit's container (protobuf SiteData). */
    static byte[] message(List<byte[]> records) {
        ByteArrayOutputStream s = new ByteArrayOutputStream(), o = new ByteArrayOutputStream();
        int n = records.size() * SIZE;
        int[] f = {PROTO, REC, SIZE, records.size(), n};
        for (int i = 0; i < f.length; i++) {
            s.write(i + 1 << 3);
            varint(s, f[i]);
        }
        s.write(6 << 3 | 2);
        varint(s, n);
        for (byte[] r : records) s.write(r, 0, SIZE);
        o.write(1 << 3 | 2);
        varint(o, s.size());
        o.write(s.toByteArray(), 0, s.size());
        return o.toByteArray();
    }

    static void varint(ByteArrayOutputStream o, int v) {
        while ((v & ~0x7f) != 0) {
            o.write(v & 0x7f | 0x80);
            v >>>= 7;
        }
        o.write(v);
    }

    // ---- live values
    private long last = -1, offset, since;
    private boolean known;

    /**
     * Google's accuracy (1 no contact, 2 unreliable, 3 low, 4 medium, 5 high) as the chip's
     * confidence.
     */
    static int confidence(int accuracy) {
        return accuracy == 4 || accuracy == 5 ? 2 : accuracy == 3 ? 1 : 0;
    }

    /**
     * Looks at the driver's values, changes nothing. @param utc UTC minus time since boot, ms
     * @return true if records should be delivered
     */
    synchronized boolean heard(DataUpdate[] a, long utc, long now) {
        for (DataUpdate u : a) {
            MetricData m = u == null ? null : u.metricData;
            if (m == null || m.dataType != LIVE || m.metricValue == null)
                continue;
            float x = m.metricValue.floatValue;
            if (!(x >= 0 && x <= 255))
                continue; // as on the chip
            if (known && Math.abs(utc - offset) > 2000) {
                pad();
                last = -1;
            } // the clock was set: the chip closes the record too
            if (!known || last < 0) {
                offset = utc;
                known = true;
            }
            long t = Math.floorDiv(m.elapsedTimeSinceBootNanos / 1000000 + offset, 1000L);
            if (t <= last)
                continue; // one value a second, and the same value may come for two listeners
            last = t;
            put(t, (int) x, confidence(m.accuracy));
        }
        if (done.isEmpty()) {
            since = now;
            return false;
        }
        while (done.size() > MOST) done.remove(0);
        return done.size() >= FULL || now - since >= LATEST;
    }

    /**
     * All finished records as messages of at most 360 records; empty if there are none. The open
     * record stays open, as on the chip.
     */
    synchronized byte[] take() {
        if (done.isEmpty())
            return new byte[0];
        byte[] b = message(done);
        done.clear();
        return b;
    }
}

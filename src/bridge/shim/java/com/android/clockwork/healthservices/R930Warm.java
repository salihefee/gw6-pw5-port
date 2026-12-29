// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.util.ArrayList;
import java.util.List;

/**
 * R930: skin temperature as Fitbit's upload records (type 13, 21 bytes), which the Pixel's health
 * chip makes (HANDOFF 34.22): UTC seconds, sensor, first reading, then 14 differences to it. One
 * reading a minute; separate records for skin and surroundings.
 */
final class R930Warm {
    static final int REC = 13, PROTO = 292, SIZE = 21, READINGS = 15, SKIN = 1, AMBIENT = 0;
    static final long
            WINDOW = 58000L,
            SLIP = 45000L; // as on the chip: a value sooner than 58 s belongs to the same reading
    final List<byte[]> done = new ArrayList<byte[]>();
    final int sensor;
    private byte[] rec;
    private int count, first;
    private long begin, start = -1, last = -1;
    private double sum;
    private int n;
    int readings;

    R930Warm(int sensor) {
        this.sensor = sensor;
    }

    /** The chip's units: skin in 1/200 of a degree, surroundings in 1/10. */
    static int units(int sensor, float c) {
        int x = (int) (c * 100);
        return sensor == SKIN ? x * 2 : x / 10;
    }

    /** One value of the sensor, in the order of time (UTC ms). */
    void add(long t, float c) {
        if (last >= 0 && t <= last)
            return;
        last = t;
        if (start >= 0 && t - start >= WINDOW)
            close();
        if (start < 0) {
            start = t;
            sum = 0;
            n = 0;
        }
        sum += c;
        n++;
    }

    private void close() {
        if (start >= 0)
            reading(start, units(sensor, (float) (sum / n)));
        start = -1;
    }

    private void reading(long t, int v) {
        readings++;
        if (rec != null) {
            int d = v - first;
            if (d >= -126 && d <= 126 && Math.abs(t - (begin + count * 60000L)) <= SLIP) {
                rec[6 + count] = (byte) d; // the first difference is at 7
                if (++count == READINGS)
                    end();
                return;
            }
            end(); // too far from the first reading, or minutes are missing
        }
        rec = new byte[SIZE];
        for (int i = 7; i < SIZE; i++) rec[i] = (byte) 0x80;
        R930Sleep.le(rec, 0, t / 1000, 4);
        rec[4] = (byte) sensor;
        R930Sleep.le(rec, 5, v, 2);
        begin = t;
        first = v;
        count = 1;
    }

    private void end() {
        if (rec != null)
            done.add(rec);
        rec = null;
    }

    /** End of the night: hands over what is open. */
    List<byte[]> finish() {
        close();
        end();
        return done;
    }
}

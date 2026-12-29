// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

/**
 * R930: steps since the last value. The driver's step value (Health Services type 1) is a running
 * total, on the Pixel as well as on Samsung's PedometerSensor, which begins at 0 when tracking
 * starts; Health Services takes the differences. All times since boot, ms.
 */
final class R930Steps {
    static final long FASTEST = 200L; // ms per step; more than that did not happen since the start
    private long begin = -1, last = -1;
    private int total = -1;
    /** The time before which the steps of the last answer did not happen, -1 unknown. */
    long before = -1;

    /** Tracking was requested. A driver that was counting already goes on with its total. */
    void started(long now) {
        if (total < 0 && begin < 0)
            begin = now;
    }

    /** Not listening any more: the next value is only a starting point. */
    void forget() {
        begin = last = -1;
        total = -1;
    }

    /** @return the steps since the last value, 0 for a repeated or late one */
    int since(long t, int n) {
        if (n < 0 || t < last)
            return 0;
        int d;
        if (total < 0)
            d = begin >= 0 && t >= begin && n <= 1 + (t - begin) / FASTEST
                    ? n
                    : 0; // else the driver has counted for longer than we listen
        else
            d = n < total ? n : n - total; // smaller: the driver has started again, as Health
                                           // Services sees it
        before = last >= 0 ? last : begin;
        total = n;
        last = t;
        return d;
    }
}

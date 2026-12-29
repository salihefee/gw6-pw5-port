// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

/**
 * R930: how strongly the wrist moves, as the Pixel's health chip works it out (Fbalg_Grok_*, its
 * feature 2; HANDOFF 34.23): the length of the acceleration, gravity taken away by a slow filter,
 * squared and added up over the last 2048 values (102.4 s), every 1024 values; the result is 16 *
 * log2, 0 to 255. Which way the watch points does not matter. Input: 20 values a second, 8192 = 1
 * g.
 */
final class R930Move {
    static final int HALF = 1024, NONE = -1;
    private long filtered, energy, energyBefore;
    private int last, count;
    private boolean full, settle;

    /** Returns the strength when a window ends here, else NONE. */
    int push(int x, int y, int z) {
        x = clamp(x);
        y = clamp(y);
        z = clamp(z);
        int d = root((int) (((long) (y * y + z * z & 0xffffffffL) + x * x) / 3)) - 4700;
        if (settle) {
            settle = false;
            filtered = 0;
            last = d;
        }
        filtered = (filtered - last + d) * 31 >> 5;
        last = d;
        energy += filtered * filtered;
        if (++count < HALF)
            return NONE;
        long sum = energyBefore + energy;
        boolean ready = full;
        energyBefore = energy;
        energy = 0;
        count = 0;
        full = true;
        return ready ? strength(sum) : NONE;
    }

    /**
     * After some lost values: the filter starts at rest again, the window goes on with what there
     * is.
     */
    void gap() {
        settle = true;
    }

    /** Start over. */
    void reset() {
        filtered = energy = energyBefore = 0;
        last = count = 0;
        full = settle = false;
    }

    private static int clamp(int v) {
        return Math.max(-32767, Math.min(32767, v));
    }

    static int root(int v) {
        return Math.min(32000, (int) Math.sqrt((float) v));
    }

    static int strength(long sum) {
        return Math.max(0, Math.min(255, log16(sum >> 6 & 0xffffffffL) - 200));
    }

    /** 16 * log2(v), the chip's way: whole numbers only. */
    static int log16(long v) {
        if (v <= 0)
            return Integer.MIN_VALUE + 200;
        int r = 0;
        for (; v < 16; v <<= 1) r -= 16;
        for (; v >= 32; v >>= 1) r += 16;
        for (int bit = 8, i = 0; i < 4; i++, bit >>= 1) {
            v = v * v >> 4;
            if (v >= 32) {
                r += bit;
                v >>= 1;
            }
        }
        return r;
    }
}

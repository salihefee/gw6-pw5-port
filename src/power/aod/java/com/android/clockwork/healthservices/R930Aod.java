// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

/**
 * R930: always-on display lets the watch sleep, as on Samsung's own system (HANDOFF 35.8). The
 * rules only; R930AodSys talks to Android. 3 = DOZE (dimmed, processor awake), 4 = DOZE_SUSPEND
 * (picture stays, processor may sleep). The dream asks for 3; some seconds later we change the same
 * request to 4. A draw wake lock turns 4 into 3 for its duration, so one is taken at every minute
 * for the clock. All calls come on one thread.
 */
public final class R930Aod {
    static final long SETTLE = 3000L, DRAW = 1000L;

    interface Sys {
        boolean on();
        int asked(); // what the dream (or we) asked the power manager for
        int shown(); // what the display really is in
        boolean swap(int from, int to); // changes the request only if it still is "from"
        void awake(long ms); // keep the processor awake, 0 = let go
        void draw(long ms); // draw wake lock
        void settle(long ms); // call settled() later, -1 = cancel
        void minute(boolean run); // call minute() at the next full minute, waking the processor
    }

    private final Sys s;
    private boolean waiting, ticking;

    R930Aod(Sys s) {
        this.s = s;
    }

    /** The display changed, or something may have. */
    void check() {
        int a = s.asked();
        if (!s.on()) {
            if (a == 4)
                s.swap(4, 3);
            stop();
            return;
        }
        if (a != 3 && a != 4) {
            stop();
            return;
        }
        if (!ticking) {
            ticking = true;
            s.minute(true);
        }
        if (a == 3 && s.shown() == 3 && !waiting) {
            waiting = true;
            s.awake(SETTLE + 500);
            s.settle(SETTLE);
        }
    }

    void settled() {
        if (!waiting)
            return;
        waiting = false;
        if (s.on() && s.shown() == 3)
            s.swap(3, 4);
        s.awake(0);
    }

    void minute() {
        if (!ticking)
            return;
        ticking = false;
        if (s.on() && s.asked() == 4)
            s.draw(DRAW);
        check(); // sets the next minute, and picks up a request for 3 that came without a display
                 // change
    }

    private void stop() {
        if (waiting) {
            waiting = false;
            s.settle(-1);
            s.awake(0);
        }
        if (ticking) {
            ticking = false;
            s.minute(false);
        }
    }
}

// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import java.util.*;
/** Runs R930Aod against a small model of the power manager, display and alarm clock. Time in ms. */
public class AodTest implements R930Aod.Sys {
    long now = 10_000, awakeTill, drawTill, settleAt = -1, minuteAt = -1;
    int asked = 0, shown = 2;
    boolean on = true;
    R930Aod r = new R930Aod(this);
    long asleep, awakeMs;
    int draws;
    List<String> log = new ArrayList<>();
    public boolean on() {
        return on;
    }
    public int asked() {
        return asked;
    }
    public int shown() {
        return shown;
    }
    public boolean swap(int f, int t) {
        if (asked != f)
            return false;
        asked = t;
        log.add(now + ":" + f + ">" + t);
        show();
        return true;
    }
    public void awake(long ms) {
        awakeTill = ms > 0 ? now + ms : now;
    }
    public void draw(long ms) {
        drawTill = now + ms;
        draws++;
        show();
    }
    public void settle(long ms) {
        settleAt = ms < 0 ? -1 : now + ms;
    }
    public void minute(boolean run) {
        minuteAt = run ? now + 60000 - now % 60000 : -1;
    }
    boolean dirty;
    void show() {
        int w = asked == 4 && now < drawTill ? 3 : asked == 0 ? 2 : asked;
        if (w != shown) {
            shown = w;
            dirty = true;
        }
    }
    void dream(int a) {
        asked = a;
        show();
    }
    void go(long ms) {
        for (long e = now + ms; now < e; now += 10) {
            show();
            if (dirty) {
                dirty = false;
                r.check();
            }
            if (settleAt >= 0 && now >= settleAt) {
                settleAt = -1;
                r.settled();
            }
            if (minuteAt >= 0 && now >= minuteAt) {
                minuteAt = -1;
                r.minute();
            }
            if (shown == 4 && now >= awakeTill)
                asleep += 10;
            else
                awakeMs += 10;
        }
    }
    static void ok(boolean b, String m) {
        if (!b)
            throw new AssertionError(m);
        System.out.println("ok   " + m);
    }
    public static void main(String[] a) {
        AodTest t = new AodTest();
        t.dream(3);
        t.go(2900);
        ok(t.shown == 3, "still DOZE before 3 s");
        t.go(300);
        ok(t.shown == 4, "DOZE_SUSPEND after 3 s");
        t.asleep = t.awakeMs = 0;
        t.draws = 0;
        t.go(600_000);
        ok(t.draws == 10, "10 redraws in 10 minutes");
        System.out.println("     may sleep " + 100 * t.asleep / 600_000 + " % of that time");
        ok(t.asleep > 580_000, "sleeps between redraws");
        t.dream(2);
        t.go(500);
        ok(t.shown == 2 && t.minuteAt < 0, "tilt: ON at once, no minute alarm left");
        t.go(5000);
        ok(t.shown == 2, "stays ON");
        t.dream(3);
        t.go(1000);
        t.dream(2);
        t.go(5000);
        ok(t.shown == 2 && t.asked == 2, "wake inside the 3 s is not overridden");
        t.dream(3);
        t.go(4000);
        ok(t.shown == 4, "suspends again");
        t.dream(1);
        t.go(4000);
        ok(t.shown == 1 && t.minuteAt < 0, "always-on display off: OFF stays OFF");
        t.dream(3);
        t.go(4000);
        t.dream(3);
        t.go(4000);
        ok(t.shown == 4, "brightness change by the dream (asks for 3 again): suspends again");
        while (t.now % 60000 != 200) t.go(10);
        ok(t.shown == 3 && t.asked == 4, "redraw at the minute");
        t.dream(3);
        t.go(64_000);
        ok(t.shown == 4, "request during a redraw is picked up within the next minute + 3 s");
        t.on = false;
        t.go(61_000);
        ok(t.shown == 3 && t.asked == 3 && t.minuteAt < 0, "switched off: back to today's DOZE");
        t.dream(0);
        t.go(5000);
        ok(t.shown == 2 && t.asked == 0, "dream ended: untouched");
        AodTest u = new AodTest();
        u.on = false;
        u.dream(3);
        u.go(200_000);
        ok(u.shown == 3 && u.log.isEmpty() && u.minuteAt < 0,
                "off from the start: nothing happens");
    }
}

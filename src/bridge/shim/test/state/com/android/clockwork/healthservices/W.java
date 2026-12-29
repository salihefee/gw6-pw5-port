// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.*;
import android.util.Log;
import com.android.server.LocalServices;
import com.google.wear.services.submersion.SubmersionNotifier;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
/** Water lock as "under water" for SystemUI. */
public class W {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s
                + (b ? "" : " sent " + SubmersionNotifier.all + " log " + Log.all));
    }
    static class Modes implements WearModeManagerInternal {
        Consumer<Object> l;
        Executor e;
        int added;
        boolean lock;
        @SuppressWarnings("unchecked")
        public <T> void addActiveStateChangeListener(String id, Executor e, Consumer<T> x) {
            if (!id.equals("touch_lock"))
                return;
            added++;
            this.e = e;
            l = (Consumer<Object>) x;
            set(lock);
        }
        void set(Object v) {
            e.execute(() -> l.accept(v));
        }
    }
    static void begin(Modes m) throws Exception {
        java.lang.reflect.Field f = R930Water.class.getDeclaredField("sWater");
        f.setAccessible(true);
        f.set(null, null);
        Handler.q.clear();
        Log.all.clear();
        SubmersionNotifier.all.clear();
        LocalServices.s = m;
    }
    static boolean sent(Integer... v) {
        Handler.run();
        return SubmersionNotifier.all.equals(Arrays.asList(v));
    }
    public static void main(String[] z) throws Exception {
        Modes m = new Modes();
        begin(m);
        R930State.phase(500);
        R930State.phase(600);
        ok("nothing before the start is complete", m.added == 0);
        R930State.phase(1000);
        ok("Water lock off at the start: nothing sent", m.added == 1 && sent());
        R930State.phase(1000);
        ok("listens once", m.added == 1);
        m.set(true);
        ok("on: under water", sent(3));
        m.set(true);
        ok("the same again: nothing", sent(3));
        m.set(false);
        ok("off: dry", sent(3, 0));
        m.set(true);
        m.set(false);
        ok("on and off at once: both, in order", sent(3, 0, 3, 0));
        m.set(null);
        ok("no value counts as off", sent(3, 0, 3, 0));
        SubmersionNotifier.fail = true;
        m.set(true);
        ok("an error stays here", sent(3, 0, 3, 0));
        SubmersionNotifier.fail = false;
        m.set(false);
        ok("and the next message arrives", sent(3, 0, 3, 0, 0));
        m = new Modes();
        m.lock = true;
        begin(m);
        R930State.phase(1000);
        ok("Water lock on at the start: sent", sent(3));
        begin(null);
        R930State.phase(1000);
        ok("no mode service: only a line in the log", sent());
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}

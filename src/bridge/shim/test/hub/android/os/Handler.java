// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
import java.util.*;
public class Handler {
    public static final ArrayDeque<Runnable> q = new ArrayDeque<>();
    public synchronized boolean post(Runnable r) {
        synchronized (q) {
            return q.add(r);
        }
    }
    public static void run() {
        for (;;) {
            Runnable r;
            synchronized (q) {
                r = q.poll();
            }
            if (r == null)
                return;
            r.run();
        }
    }
}

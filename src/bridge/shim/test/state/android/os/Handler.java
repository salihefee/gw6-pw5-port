// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
import java.util.*;
public class Handler {
    public static final ArrayDeque<Runnable> q = new ArrayDeque<>();
    public boolean post(Runnable r) {
        q.add(r);
        return true;
    }
    public static void run() {
        while (!q.isEmpty()) q.poll().run();
    }
    /** Later ones run when the virtual clock gets there. */
    public static final TreeMap<Long, List<Runnable>> later = new TreeMap<>();
    public static int ran;
    public boolean postDelayed(Runnable r, long d) {
        later.computeIfAbsent(SystemClock.ms + d, k -> new ArrayList<>()).add(r);
        return true;
    }
    public static void forward(long d) {
        long end = SystemClock.ms + d;
        run();
        while (!later.isEmpty() && later.firstKey() <= end) {
            SystemClock.ms = later.firstKey();
            for (Runnable r : later.pollFirstEntry().getValue()) {
                ran++;
                r.run();
            }
            run();
        }
        SystemClock.ms = end;
    }
}

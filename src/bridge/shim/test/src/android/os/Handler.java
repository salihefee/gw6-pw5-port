// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
import java.util.*;
public class Handler {
    public static boolean hold;
    public static final ArrayDeque<Runnable> q = new ArrayDeque<>();
    public boolean post(Runnable r) {
        return postDelayed(r, 0);
    }
    public boolean postDelayed(Runnable r, long ms) {
        if (hold)
            q.add(r);
        else
            r.run();
        return true;
    }
    public static int step(int n) {
        int k = 0;
        while (k < n && !q.isEmpty()) {
            q.poll().run();
            k++;
        }
        return k;
    }
}

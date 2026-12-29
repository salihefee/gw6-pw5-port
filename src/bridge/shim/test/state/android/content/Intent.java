// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.content;
import java.util.*;
public class Intent {
    public static final String ACTION_BATTERY_CHANGED = "android.intent.action.BATTERY_CHANGED",
                               ACTION_SHUTDOWN = "android.intent.action.ACTION_SHUTDOWN";
    String a;
    Map<String, Integer> x = new HashMap<>();
    public Intent(String s) {
        a = s;
    }
    public Intent put(String k, int v) {
        x.put(k, v);
        return this;
    }
    public int getIntExtra(String k, int d) {
        return x.getOrDefault(k, d);
    }
}

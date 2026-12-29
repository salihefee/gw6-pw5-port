// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.google.wear.services.submersion;
import java.util.*;
/** Notes what SystemUI would be told. */
public class SubmersionNotifier {
    public static final List<Integer> all = new ArrayList<>();
    public static boolean fail;
    public SubmersionNotifier(android.content.Context c) {
        if (c == null)
            throw new NullPointerException();
    }
    public void notifySubmersionLevel(int level) {
        if (fail)
            throw new IllegalStateException();
        all.add(level);
    }
}

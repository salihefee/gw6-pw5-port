// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.app;
public class ActivityThread {
    static ActivityThread t = new ActivityThread();
    public static ActivityThread currentActivityThread() {
        return t;
    }
    public android.content.Context getSystemContext() {
        return android.content.Context.one;
    }
}

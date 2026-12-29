// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public class SystemClock {
    public static long ms = 1000;
    public static long uptimeMillis() {
        return ms;
    }
    public static long elapsedRealtimeNanos() {
        return 777L;
    }
    public static long elapsedRealtime() {
        return ms;
    }
}

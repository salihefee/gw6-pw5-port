// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public class SystemClock {
    public static long ns = 1;
    public static long elapsedRealtimeNanos() {
        return ns;
    }
}

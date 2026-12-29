// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.util;
public class Log {
    static int p(String l, String m, Throwable t) {
        System.out.println("   " + l + " " + m + (t == null ? "" : " " + t));
        return 0;
    }
    public static int i(String a, String b) {
        return p("I", b, null);
    }
    public static int w(String a, String b) {
        return p("W", b, null);
    }
    public static int e(String a, String b, Throwable t) {
        return p("E", b, t);
    }
    public static int e(String a, String b) {
        return 0;
    }
}

// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.server;
public class LocalServices {
    public static Object s;
    public static boolean fail;
    public static <T> T getService(Class<T> c) {
        if (fail)
            throw new IllegalStateException("x");
        return c.cast(s);
    }
}

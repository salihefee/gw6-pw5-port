// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public final class Temperature {
    public static final int TYPE_DISPLAY = 11;
    public final float value;
    public final int type, status;
    public final String name;
    public Temperature(float v, int t, String n, int s) {
        value = v;
        type = t;
        name = n;
        status = s;
    }
}

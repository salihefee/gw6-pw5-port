// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
import java.util.*;
public class SystemProperties {
    public static List<String> all = new ArrayList<>(), bezel = new ArrayList<>();
    public static void set(String k, String v) {
        if (k.equals("debug.r930.bezel")) {
            bezel.add(v);
            return;
        }
        if (!k.equals("debug.r930.state"))
            throw new RuntimeException(k);
        all.add(v);
    }
}

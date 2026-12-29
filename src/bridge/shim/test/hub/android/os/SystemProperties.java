// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
import java.util.*;
public class SystemProperties {
    public static Map<String, String> m = new HashMap<>();
    public static String get(String k, String d) {
        return m.getOrDefault(k, d);
    }
}

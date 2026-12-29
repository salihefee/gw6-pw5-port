// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public class FileUtils {
    public static String last;
    public static int setPermissions(String p, int m, int u, int g) {
        last = p + " " + Integer.toOctalString(m) + " " + u + " " + g;
        return 0;
    }
}

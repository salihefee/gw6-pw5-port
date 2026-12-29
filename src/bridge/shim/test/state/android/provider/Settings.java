// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.provider;
public class Settings {
    public static class Global {
        public static int getInt(android.content.ContentResolver r, String k, int d) {
            return r.v.getOrDefault(k, d);
        }
        public static android.net.Uri getUriFor(String s) {
            return new android.net.Uri(s);
        }
    }
}

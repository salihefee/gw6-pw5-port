// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.content;
import java.util.*;
public class ContentResolver {
    public Map<String, Integer> v = new HashMap<>();
    public Map<String, android.database.ContentObserver> o = new HashMap<>();
    public void registerContentObserver(
            android.net.Uri u, boolean d, android.database.ContentObserver c) {
        o.put(u.s, c);
    }
    public void set(String k, int n) {
        v.put(k, n);
        android.database.ContentObserver c = o.get(k);
        if (c != null)
            new android.os.Handler().post(() -> c.onChange(false, null));
    }
}

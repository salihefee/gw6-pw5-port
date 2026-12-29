// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.content;
import java.util.*;
/** Keeps what is registered; send() delivers like Android: over the receiver's handler. */
public class Context {
    public static Context one = new Context();
    public Map<String, List<BroadcastReceiver>> r = new HashMap<>();
    public Map<String, Intent> sticky = new HashMap<>();
    ContentResolver cr = new ContentResolver();
    public ContentResolver getContentResolver() {
        return cr;
    }
    public Intent registerReceiver(
            BroadcastReceiver b, IntentFilter f, String p, android.os.Handler h) {
        r.computeIfAbsent(f.a, k -> new ArrayList<>()).add(b);
        Intent s = sticky.get(f.a);
        if (s != null)
            h.post(() -> b.onReceive(this, s));
        return s;
    }
    public void send(Intent i) {
        sticky.put(i.a, i);
        for (BroadcastReceiver b : r.getOrDefault(i.a, List.of()))
            new android.os.Handler().post(() -> b.onReceive(this, i));
    }
}

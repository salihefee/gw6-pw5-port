// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

import com.android.clockwork.healthservices.*;
import java.io.*;
import java.util.*;
/**
 * stdin: int count, then per case int n, n longs (UTC s), 4n bytes; stdout per case:
 * complete;count;hex minutes in parts of 60;hex summary;mid;used
 */
public class Night {
    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
    public static void main(String[] a) throws Exception {
        DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
        int k = in.readInt();
        StringBuilder o = new StringBuilder();
        while (k-- > 0) {
            int n = in.readInt();
            long[] t = new long[n];
            for (int i = 0; i < n; i++) t[i] = in.readLong();
            byte[] r = new byte[4 * n];
            in.readFully(r);
            R930Spo2Calc c = new R930Spo2Calc();
            boolean ok = c.run(t, r, n);
            R930Spo2Night g = new R930Spo2Night(c);
            if (ok != n > 0)
                throw new Error();
            StringBuilder m = new StringBuilder();
            for (int i = 0; i < g.count; i += 60)
                m.append(i > 0 ? "," : "").append(hex(g.minutes(i, Math.min(g.count, i + 60))));
            o.append(g.complete + ";" + g.count + ";" + m + ";" + hex(g.summary()) + ";"
                    + Arrays.toString(c.mid) + ";" + Arrays.toString(c.used) + "\n");
        }
        System.out.print(o);
    }
}

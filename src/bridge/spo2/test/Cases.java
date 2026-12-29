// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

import com.android.clockwork.healthservices.R930Spo2Calc;
import java.io.*;
import java.util.*;
/** stdin: int count, then per case int n + 4n bytes; stdout: one line per case. */
public class Cases {
    public static void main(String[] a) throws Exception {
        DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
        PrintStream o = new PrintStream(new BufferedOutputStream(System.out, 1 << 20));
        int k = in.readInt();
        while (k-- > 0) {
            int n = in.readInt();
            byte[] r = new byte[4 * n];
            in.readFully(r);
            long[] t = new long[n];
            for (int i = 0; i < n; i++) t[i] = 1000L * i;
            R930Spo2Calc c = new R930Spo2Calc();
            c.run(t, r, n);
            o.println(c.ref + ";" + c.mean + ";" + c.lowCount + ";" + c.minCoverage + ";"
                    + c.secCoverage + ";" + Arrays.toString(c.sec) + ";"
                    + Arrays.toString(c.minTime) + ";" + Arrays.toString(c.low) + ";"
                    + Arrays.toString(c.mid) + ";" + Arrays.toString(c.high) + ";" + c.drops);
        }
        o.flush();
    }
}

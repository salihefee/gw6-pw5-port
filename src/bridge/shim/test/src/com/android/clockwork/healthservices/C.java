// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import com.google.android.clockwork.healthservices.types.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
/** Our side of test/pixel.py: plays a scenario and prints what would go to Fitbit. */
public class C {
    static DataUpdate u(int type, long ms, int i, float v, int acc) {
        DataUpdate u = new DataUpdate();
        u.metricData = new MetricData();
        u.metricData.dataType = type;
        u.metricData.elapsedTimeSinceBootNanos = ms * 1000000;
        u.metricData.accuracy = (byte) acc;
        u.metricData.metricValue = new MetricValue();
        u.metricData.metricValue.intValue = i;
        u.metricData.metricValue.floatValue = v;
        return u;
    }
    public static void main(String[] z) throws Exception {
        List<String> l = Files.readAllLines(Paths.get(z[0]));
        String[] f = l.get(0).split(" ");
        long base = Long.parseLong(f[0]);
        R930Day d = new R930Day();
        d.loaded = true;
        d.sensing(true);
        d.heard(new DataUpdate[0], 1700000000000L);
        d.fat = Integer.parseInt(f[1]);
        d.cardio = Integer.parseInt(f[2]);
        d.peak = Integer.parseInt(f[3]);
        d.rest = Integer.parseInt(f[4]);
        d.age = Integer.parseInt(f[5]);
        d.male = f[6].equals("1");
        List<long[]> e = new ArrayList<>();
        R930Warm[][] w = {{new R930Warm(0), new R930Warm(1)}, {new R930Warm(0), new R930Warm(1)}};
        for (String s : l.subList(1, l.size())) {
            f = s.split(" ");
            if (f[0].equals("t")) {
                int i = Integer.parseInt(f[1]);
                long t = Long.parseLong(f[2]);
                w[i][1].add(t, (float) Double.parseDouble(f[3]));
                w[i][0].add(t, (float) Double.parseDouble(f[4]));
            } else
                e.add(new long[] {Long.parseLong(f[1]), f[0].equals("h") ? 1 : 0,
                        Long.parseLong(f[2]), f.length > 3 ? Long.parseLong(f[3]) : 0});
        }
        e.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        long off = 1700000000000L;
        List<String> o = new ArrayList<>();
        e.add(new long[] {e.get(e.size() - 1)[0] + 1000, 1, 60, 5});
        e.add(new long[] {e.get(e.size() - 1)[0] + 400000, 1, 60, 5});
        for (long[] x : e) {
            if (x[1] == 1)
                d.heard(new DataUpdate[] {u(20482, x[0] - off, 0, x[2], (int) x[3])}, off);
            else
                d.motion(x[0] - off, (int) x[2]);
            for (R930Day.Out q : d.take()) {
                byte[] m = q.message;
                if (q.at >= base + 100 * 60000L)
                    continue;
                o.add(q.at + " " + q.type + " "
                        + (q.type == 65537 ? (m[3] > 0 ? 1
                                                             : m[5] > 0 ? 2
                                                                        : 3)
                                                + " " + m[1]
                                           : String.format(Locale.ROOT, "%.2f",
                                                     ByteBuffer.wrap(m)
                                                             .order(ByteOrder.LITTLE_ENDIAN)
                                                             .getFloat(1))));
            }
        }
        o.sort(Comparator.comparingLong((String s) -> Long.parseLong(s.split(" ")[0]))
                        .thenComparing(s -> s));
        for (String s : o) System.out.println("d " + s);
        for (int i = 0; i < 2; i++)
            for (int k = 0; k < 2; k++)
                for (byte[] r : w[i][k].finish()) {
                    StringBuilder b = new StringBuilder();
                    for (byte x : r) b.append(String.format("%02x", x));
                    System.out.println("r " + i + " " + k + " " + b);
                }
    }
}

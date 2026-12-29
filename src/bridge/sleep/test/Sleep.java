// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Night recording -> records: java Sleep <recording> <output folder> [Fitbit's stored heart rate,
 * "<ms> <bpm> <confidence>" per line]
 */
public class Sleep {
    /**
     * Random beats with pauses of all lengths, to compare with the Pixel's own code: java Sleep
     * random <seed> <file>
     */
    static void random(long seed, String f) throws Exception {
        Random r = new Random(seed);
        R930SleepBeats w = new R930SleepBeats();
        long t = 1798327000000L + r.nextInt(1000);
        int rr = 900;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (PrintWriter p = new PrintWriter(f + ".txt")) {
            for (int i = 0; i < 2500; i++) {
                int k = r.nextInt(1000), start = 0;
                if (k < 40) {
                    start = 1;
                    t += k < 10      ? r.nextInt(1100)
                            : k < 30 ? r.nextInt(17000)
                            : k < 38 ? r.nextInt(3000000)
                                     : r.nextInt(500000000);
                } else {
                    rr = Math.max(260, Math.min(2100, rr + r.nextInt(161) - 80));
                    t += k < 50 ? 200 + r.nextInt(2200) : rr;
                }
                p.println(t + " " + start);
                w.add(t, start != 0);
            }
        }
        w.finish();
        for (byte[] b : w.blocks) o.write(b);
        Files.write(Paths.get(f + ".bin"), o.toByteArray());
    }

    /**
     * Heart rate for every second: from the beats (mean of 14 s before to 6 s after, like
     * Samsung's own value), from the first stored value on Fitbit's own.
     */
    static byte[] heart(R930Sleep s, String stored, String log) throws Exception {
        TreeMap<Long, int[]> v = new TreeMap<>();
        List<long[]> c = s.calls();
        long end = c.get(c.size() - 1)[0], first = Long.MAX_VALUE;
        for (String l : Files.readAllLines(Paths.get(stored))) {
            String[] p = l.split(" ");
            long t = Long.parseLong(p[0]) / 1000;
            if (t < end / 1000 + 600
                    && !p[1].equals("0")) { // not the 0 when the watch was taken off
                v.putIfAbsent(t, new int[] {Integer.parseInt(p[1]), Integer.parseInt(p[2])});
                first = Math.min(first, t);
            }
        }
        int a = 0, made = 0;
        for (long t = c.get(0)[0] / 1000 + 14; t < Math.min(first, end / 1000 - 6); t++) {
            while (c.get(a)[0] < (t - 14) * 1000) a++;
            long sum = 0;
            int n = 0;
            for (int i = Math.max(a, 1); i < c.size() && c.get(i)[0] <= (t + 6) * 1000; i++)
                if (c.get(i)[1] == 0) {
                    sum += c.get(i)[0] - c.get(i - 1)[0];
                    n++;
                }
            if (sum >= 12000) {
                v.put(t, new int[] {(int) Math.round(60000.0 * n / sum), 2});
                made++;
            }
        }
        R930Heart h = new R930Heart();
        try (PrintWriter w = new PrintWriter(log)) {
            for (Map.Entry<Long, int[]> e : v.entrySet()) {
                h.put(e.getKey(), e.getValue()[0], e.getValue()[1]);
                w.println(e.getKey() + " " + e.getValue()[0] + " " + e.getValue()[1]);
            }
        }
        h.pad();
        System.out.println("heart rate: " + made + " s from beats, " + (v.size() - made)
                + " s stored by Fitbit, records " + h.done.size());
        return R930Heart.message(h.done);
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("random")) {
            random(Long.parseLong(a[1]), a[2]);
            return;
        }
        ByteBuffer d =
                ByteBuffer.wrap(Files.readAllBytes(Paths.get(a[0]))).order(ByteOrder.LITTLE_ENDIAN);
        R930Sleep s = new R930Sleep();
        int n = 0;
        while (d.remaining() >= 12) {
            d.get();
            int type = d.get() & 255, len = d.getShort() & 0xffff;
            long ms = d.getLong();
            if (len > d.remaining())
                break;
            byte[] b = new byte[len];
            d.get(b);
            if (type == 31 && s.add(b, ms))
                n++;
        }
        List<byte[]> L = s.levelRecords(), B = s.beatRecords();
        System.out.println("packets " + n + ", minutes " + s.minutes.size() + ", runs " + s.runs
                + ", beats not used " + s.dropped);
        System.out.println("movement records " + L.size() + ", heartbeat records " + B.size());
        try (PrintWriter w = new PrintWriter(a[1] + "/beats.txt")) {
            for (byte[] b : B)
                for (long[] r : R930SleepBeats.read(b)) w.println(r[0] + " " + r[1]);
        }
        try (PrintWriter w = new PrintWriter(a[1] + "/levels.txt")) {
            for (byte[] b : L) {
                StringBuilder t = new StringBuilder();
                for (byte x : b) t.append(String.format("%02x", x));
                w.println(t);
            }
        }
        try (PrintWriter w = new PrintWriter(a[1] + "/minutes.txt")) {
            for (R930Sleep.Minute m : s.minutes)
                w.println(m.end + " level " + m.level + " wake " + m.wake + " count " + m.count
                        + " beats " + m.beats);
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] b : B) o.write(b);
        Files.write(Paths.get(a[1], "blocks.bin"), o.toByteArray());
        Files.write(Paths.get(a[1], "levels.bin"), s.levelMessage());
        Files.write(Paths.get(a[1], "beats.bin"), s.beatMessage());
        o.reset();
        o.write(s.levelMessage());
        o.write(s.beatMessage());
        if (a.length > 2)
            o.write(heart(s, a[2], a[1] + "/heart.txt"));
        Files.write(Paths.get(a[1], "sleep.bin"),
                o.toByteArray()); // two messages in a row are one with two parts
        try (PrintWriter w = new PrintWriter(a[1] + "/feed.txt")) {
            for (long[] c : s.calls()) w.println(c[0] + " " + c[1]);
        }
    }
}

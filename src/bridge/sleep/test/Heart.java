// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * "<ms> <bpm> <confidence>" per line -> records: java Heart feed <file> <out>; random input: java
 * Heart random <seed> <file>
 */
public class Heart {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("random")) {
            Random r = new Random(Long.parseLong(a[1]));
            long t = 1798327000L;
            int hr = 60, c = 2;
            try (PrintWriter w = new PrintWriter(a[2])) {
                for (int i = 0; i < 2500; i++) {
                    int k = r.nextInt(1000);
                    t += k < 900      ? 1
                            : k < 970 ? 1 + r.nextInt(6)
                            : k < 985 ? r.nextInt(200)
                            : k < 990 ? r.nextInt(20000)
                            : k < 995 ? 0
                                      : -r.nextInt(30);
                    int j = r.nextInt(100), h = hr, d = c;
                    hr = j < 40      ? hr
                            : j < 90 ? hr + r.nextInt(5) - 2
                            : j < 97 ? hr + r.nextInt(41) - 20
                            : j < 98 ? 0
                                     : 40 + r.nextInt(160);
                    hr = Math.max(0, Math.min(255, hr));
                    if (r.nextInt(30) == 0)
                        c = r.nextInt(4);
                    w.println(t * 1000 + r.nextInt(1000) + " " + hr + " " + c);
                }
            }
            return;
        }
        R930Heart h = new R930Heart();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (String l : Files.readAllLines(Paths.get(a[1]))) {
            String[] p = l.split(" ");
            h.put(Long.parseLong(p[0]) / 1000, Integer.parseInt(p[1]), Integer.parseInt(p[2]));
        }
        for (byte[] b : h.done) o.write(b);
        Files.write(Paths.get(a[2]), o.toByteArray());
    }
}

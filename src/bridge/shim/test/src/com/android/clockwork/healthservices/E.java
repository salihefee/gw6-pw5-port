// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import com.google.android.clockwork.healthservices.types.*;
import java.nio.file.*;
import java.util.*;
/** Our side of test/energy.py: plays the inputs and prints what R930Energy makes of them. */
public class E {
    static float f(String s) {
        return Float.intBitsToFloat((int) Long.parseLong(s));
    }
    public static void main(String[] z) throws Exception {
        R930Day.sDir = Files.createTempDirectory("r930e").toFile();
        R930Energy e = null;
        long utc = 1798400040000L / 60000 * 60000;
        StringBuilder o = new StringBuilder();
        long last = 0;
        List<DataUpdate> none = new ArrayList<>();
        for (String s : Files.readAllLines(Paths.get(z[0]))) {
            String[] f = s.split(" ");
            switch (f[0]) {
                case "n":
                    e = new R930Energy();
                    e.load();
                    break;
                case "p":
                    e.profile(f(f[1]), f(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]));
                    break;
                case "q": {
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    b.write(8);
                    R930Heart.varint(b, Integer.parseInt(f[1]));
                    e.configure(3, b.toByteArray());
                    break;
                }
                case "c": {
                    int[] v = new int[6];
                    for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(f[i + 1]);
                    e.gait = v[5];
                    int r = e.close(v[0], v[1], v[2], v[3], v[4]);
                    o.append("c " + r + " " + e.gait + " " + e.resting + "\n");
                    break;
                }
                case "begin":
                    e.start(600000, utc, true);
                    e.sensing(true);
                    break;
                case "h":
                case "s": {
                    long t = Long.parseLong(f[1]);
                    boolean h = f[0].equals("h");
                    e.heard(new DataUpdate[] {C.u(h ? 20482 : 1, t, h ? 0 : Integer.parseInt(f[2]),
                                    h ? Integer.parseInt(f[2]) : 0,
                                    h ? Integer.parseInt(f[3]) : 0)},
                            t + 5, utc);
                    last = t;
                    break;
                }
                case "a":
                    e.moved(Long.parseLong(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]),
                            Integer.parseInt(f[4]));
                    break;
                case "end":
                    e.heard(new DataUpdate[0], Long.parseLong(f[1]) + R930Energy.LATE, utc);
                    for (R930Energy.Out x : e.take())
                        if (x.at < Long.parseLong(f[1]))
                            o.append(String.format(
                                    "m %d %08x\n", x.at, Float.floatToRawIntBits(x.total)));
                    break;
            }
        }
        System.out.print(o);
    }
}

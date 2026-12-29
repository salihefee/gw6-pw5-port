// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

/** Motion strength of a file with three numbers a line, for motion.py. */
final class M {
    public static void main(String[] a) throws Exception {
        R930Move m = new R930Move();
        int n = 0;
        for (String l : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(a[0]))) {
            String[] p = l.split(" ");
            int s = m.push(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
            n++;
            if (s != R930Move.NONE)
                System.out.println(n + " " + s);
        }
    }
}

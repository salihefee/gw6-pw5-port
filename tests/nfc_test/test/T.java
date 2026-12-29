// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.tag;
import java.io.*;
public class T {
    static int bad;
    static byte[] h(String s) {
        s = s.replace(" ", "");
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++)
            r[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return r;
    }
    static String x(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte v : b) s.append(String.format("%02X", v));
        return s.toString();
    }
    static void is(String n, String a, String b) {
        boolean ok = a.equals(b);
        if (!ok)
            bad++;
        System.out.println((ok ? "PASS " : "FAIL ") + n + (ok ? "" : ": " + a + " != " + b));
    }
    static String read(Tag t, int step) { // as Android's reader does it
        String ok = "9000";
        if (!x(t.answer(h("00A4040007D276000085010100"))).equals(ok))
            return "app";
        if (!x(t.answer(h("00A4000C02E103"))).equals(ok))
            return "cc";
        byte[] cc = t.answer(h("00B000000F"));
        if (cc.length != 17 || cc[9] != (byte) 0xE1 || cc[10] != 4)
            return "cc content";
        int mle = (cc[3] & 255) << 8 | cc[4] & 255;
        if (!x(t.answer(h("00A4000C02E104"))).equals(ok))
            return "file";
        byte[] l = t.answer(h("00B0000002"));
        int n = (l[0] & 255) << 8 | l[1] & 255;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        step = Math.min(step, mle);
        for (int i = 0; i < n;) {
            int k = Math.min(step, n - i);
            byte[] r = t.answer(h(String.format("00B0%04X%02X", 2 + i, k)));
            if (r.length != k + 2)
                return "read " + r.length;
            o.write(r, 0, k);
            i += k;
        }
        byte[] m = o.toByteArray();
        if (x(m).startsWith("D101") && m[3] == 'U' && m[4] == 4 && (m[2] & 255) == m.length - 4)
            return "https://" + new String(m, 5, m.length - 5);
        return x(m);
    }
    public static void main(String[] a) {
        String L = "https://example.com";
        Tag t = new Tag("example.com");
        is("whole read", read(t, 255), L);
        is("done seen", "" + t.done, "true");
        t.reset();
        is("3 bytes at a time", read(t, 3), L);
        is("again without reset", read(t, 59), L);
        t.reset();
        is("file before app", x(t.answer(h("00A4000C02E104"))), "6A82");
        is("read before file", x(t.answer(h("00B0000002"))), "6A82");
        is("other app", x(t.answer(h("00A4040007A0000000041010"))), "6A82");
        is("write refused", x(t.answer(h("00D600000100"))), "6D00");
        is("cut command", x(t.answer(h("00A40400"))), "6D00");
        is("short data", x(t.answer(h("00A4040007D276"))), "6D00");
        is("empty", x(t.answer(new byte[0])), "6D00");
        read(t, 255);
        is("past the end", x(t.answer(h("00B00FFF02"))), "6B00");
        is("200 character link", "" + (read(new Tag("e".repeat(200)), 255).length()), "208");
        System.out.println(bad == 0 ? "ALL PASS" : bad + " FAILED");
        System.exit(bad);
    }
}

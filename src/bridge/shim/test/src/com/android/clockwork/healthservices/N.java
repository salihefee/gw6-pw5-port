// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.os.*;
import com.google.android.clockwork.healthservices.types.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
/**
 * Automatic nights: java N <recording from the simulator> <sleep.bin sent on 27 December> <folder
 * for results>
 */
public class N {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static HealthService h;
    static File d;
    static byte[] R;
    static void fresh() throws Exception {
        Handler.q.clear();
        Handler.hold = true;
        d = Files.createTempDirectory("r930").toFile();
        R930Auto.sDir = d;
        R930Auto.sWatch = null;
        R930Spo2.sWanted = 0;
        R930Spo2.sBefore = R930Spo2.sSaved = -1;
        R930Spo2.sFirst = 0;
        SystemClock.ms = 1000;
        h = new HealthService();
        R930Spo2.attach(h);
        SystemProperties.v = "";
    }
    static void put(String m, byte[] b) throws Exception {
        Files.write(new File(d, m + ".night").toPath(), b);
    }
    static boolean is(String x) {
        return new File(d, x).exists();
    }
    static final int[] BOTH = {1, 65538, 65539, 65540};
    static int want() throws Exception {
        File f = new File(d, "want");
        return f.exists() ? Files.readAllBytes(f.toPath())[0] : -1;
    }
    static void restart() {
        Handler.q.clear();
        R930Auto.sWatch = null;
        R930Spo2.sWanted = 0;
        R930Spo2.sBefore = R930Spo2.sSaved = -1;
        R930Spo2.sFirst = 0;
        SystemClock.ms = 1000;
        h = new HealthService();
        R930Spo2.attach(h);
    }
    static R930Auto.Night night(byte[] b) {
        return new R930Auto.Night(b, System.currentTimeMillis());
    }
    static byte[] edit(byte[] b, int what) {
        ByteBuffer x = ByteBuffer.wrap(b.clone()).order(ByteOrder.LITTLE_ENDIAN);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int k = 0;
        for (int p = 0; p + 12 <= b.length;) {
            int l = x.getShort(p + 2) & 0xffff, t = b[p + 1] & 255;
            if (p + 12 + l > b.length)
                break;
            k++;
            if (what == 1 && t == 36 && k % 3 == 0)
                x.putInt(p + 18,
                        (x.getInt(p + 18) + 18 * 3600000) % 86400000); // chip without its clock
            if (what == 2)
                x.putLong(p + 4, x.getLong(p + 4) + 9 * 3600000L * 24); // recorded in the future
            if (what == 4)
                x.putInt(p + 18, x.getInt(p + 18));
            if (!(what == 3 && t == 31) && !(what == 5 && t == 36)) {
                o.write(x.array(), p, 12 + l);
                if (what == 6)
                    o.write(x.array(), p, 12 + l);
            }
            p += 12 + l;
        }
        return o.toByteArray();
    }
    static byte[] cat(byte[][] m, int from, int to) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = from; i < to; i++) o.write(m[i], 0, m[i].length);
        return o.toByteArray();
    }
    public static void main(String[] z) throws Exception {
        R = Files.readAllBytes(Paths.get(z[0]));
        byte[] sent = Files.readAllBytes(Paths.get(z[1]));
        long t0 = System.nanoTime();
        R930Auto.Night g = night(R);
        System.out.println("-- " + g + ", " + (System.nanoTime() - t0) / 1000000 + " ms");
        int k = g.sleep.size();
        byte[] s = cat(g.messages(), 0, k);
        Files.write(Paths.get(z[2], "auto_sleep.bin"), s);
        Files.write(Paths.get(z[2], "auto_oxygen.bin"), g.oxygen);
        ok("sleep is what was sent and accepted on 27 December",
                k == 1 && s.length > 9000 && Arrays.equals(s, Arrays.copyOf(sent, s.length)));
        ok("oxygen complete, average 98-100",
                g.complete && g.average >= 980 && g.average <= 1000 && g.good >= 40);
        ok("no message over the limit", g.oxygen.length < 60000 && s.length < 60000);
        fresh();
        put("20261227-022402", R);
        ok("nothing before Fitbit asks", Handler.q.isEmpty() && is("20261227-022402.night"));
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        ok("nothing while only one number is wanted",
                h.data.isEmpty() && is("20261227-022402.night"));
        R930Spo2.started(BOTH);
        Handler.step(9);
        ok("waiting night goes at the start request",
                h.data.size() == 1 && h.data.get(0).length == 2 && is("20261227-022402.sent")
                        && !is("20261227-022402.night") && !is("20261227-022402.work"));
        DataUpdate[] u = h.data.get(0);
        ok("numbers and bytes",
                u[0].metricData.dataType == 65539 && u[1].metricData.dataType == 65538
                        && Arrays.equals(u[0].metricData.metricValue.byteArrayValue, s)
                        && Arrays.equals(u[1].metricData.metricValue.byteArrayValue, g.oxygen)
                        && u[0].metricData.metricValue.type == 2);
        R930Spo2.started(BOTH);
        R930Spo2.flushing();
        Handler.step(9);
        ok("not sent again", h.data.size() == 1);
        put("20261228-010203", R);
        FileObserver.last.onEvent(FileObserver.MOVED_TO, "20261228-010203.night");
        ok("folder is watched", FileObserver.last.on && FileObserver.last.path.equals(d.getPath()));
        Handler.step(9);
        ok("next night goes by itself", h.data.size() == 2 && is("20261228-010203.sent"));
        FileObserver.last.onEvent(FileObserver.MOVED_TO, "20261228-010203.sent");
        FileObserver.last.onEvent(FileObserver.MOVED_TO, null);
        ok("other names ignored", Handler.q.isEmpty());
        put("20261228-010203", R);
        R930Auto.check();
        Handler.step(9);
        ok("same name again is refused", h.data.size() == 2 && is("20261228-010203.bad"));
        put("20261229-010203", R);
        R930Spo2.flushing();
        Handler.step(9);
        ok("a flush also finds it", h.data.size() == 3);
        fresh();
        put("a1", R);
        put("a2", R);
        put("a3", R);
        R930Spo2.started(BOTH);
        Handler.step(20);
        ok("three waiting nights, one after the other",
                h.data.size() == 3 && is("a1.sent") && is("a3.sent"));
        fresh();
        put("b", new byte[0]);
        put("c", new byte[] {1, 2, 3});
        put("d", Arrays.copyOf(R, 300));
        byte[] j = new byte[50000];
        new Random(1).nextBytes(j);
        put("e", j);
        put("f", R);
        R930Spo2.started(BOTH);
        Handler.step(20);
        ok("empty, short, cut and random files are put aside, the next is sent",
                h.data.size() == 1 && is("b.bad") && is("c.bad") && is("d.bad") && is("e.bad")
                        && is("f.sent"));
        fresh();
        h.fail = true;
        put("g", R);
        R930Spo2.started(BOTH);
        Handler.step(9);
        ok("error in the service: put aside, not repeated",
                is("g.bad") && Handler.q.isEmpty() && R930Spo2.sOwn == null);
        fresh();
        new File(d, "h.work").createNewFile();
        put("h", R);
        R930Spo2.started(BOTH);
        Handler.step(9);
        ok("a night that was open during a crash is not tried again",
                h.data.isEmpty() && is("h.bad"));
        fresh();
        SystemProperties.v = "0";
        put("i", R);
        R930Spo2.started(BOTH);
        Handler.step(9);
        ok("off switch", h.data.isEmpty() && is("i.night"));
        fresh();
        R930Spo2.started(BOTH);
        R930Spo2.stopped(BOTH);
        put("k", R);
        R930Auto.check();
        Handler.step(9);
        ok("waits after Fitbit's stop", h.data.isEmpty() && is("k.night"));
        R930Spo2.started(BOTH);
        Handler.step(9);
        ok("and goes at the next start", h.data.size() == 1);
        R930Auto.Night a = night(edit(R, 1));
        ok("chip without clock: still complete, " + a.shifted + " packets",
                a.shifted > 5 && a.complete && Math.abs(a.seconds - g.seconds) < 60
                        && Math.abs(a.average - g.average) <= 3);
        a = night(edit(R, 2));
        ok("times in the future are not used", a.sleep.isEmpty() && a.oxygen.length == 0);
        a = night(edit(R, 3));
        ok("only blood oxygen",
                a.sleep.isEmpty() && Arrays.equals(a.oxygen, g.oxygen) && a.types().length == 1
                        && a.types()[0] == 65538);
        a = night(edit(R, 5));
        ok("only sleep", a.sleep.size() == 1 && a.oxygen.length == 0 && a.types()[0] == 65539);
        a = night(edit(R, 6));
        ok("every packet twice changes nothing",
                Arrays.equals(a.oxygen, g.oxygen) && Arrays.equals(cat(a.messages(), 0, 1), s));
        int cut = 0;
        for (int i = 0; i < 300; i++) {
            byte[] c = Arrays.copyOf(R, new Random(i).nextInt(R.length));
            try {
                night(c);
            } catch (Throwable t) {
                cut++;
                t.printStackTrace(System.out);
            }
        }
        ok("300 files cut anywhere: no error", cut == 0);
        cut = 0;
        for (int i = 0; i < 200; i++) {
            Random r = new Random(i);
            byte[] c = R.clone();
            for (int q = 0; q < 200; q++) c[r.nextInt(c.length)] = (byte) r.nextInt();
            try {
                night(c);
            } catch (Throwable t) {
                cut++;
                if (cut == 1)
                    t.printStackTrace(System.out);
            }
        }
        ok("200 damaged files: no error (" + cut + ")", cut == 0);
        // Fitbit asks, we deliver; Fitbit stops, we stop
        fresh();
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        ok("file for the recorder: sleep only", want() == 2);
        R930Spo2.started(new int[] {65538});
        Handler.step(9);
        ok("plus oxygen", want() == 3);
        R930Spo2.started(new int[] {65540});
        Handler.step(9);
        ok("plus skin temperature", want() == 7);
        R930Spo2.stopped(new int[] {65538});
        Handler.step(9);
        ok("oxygen stopped", want() == 6);
        fresh();
        R930Spo2.started(new int[] {1, 2, 20482});
        Handler.step(9);
        ok("other numbers leave no file", want() == -1);
        fresh();
        put("m", R);
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        boolean w = h.data.isEmpty() && is("m.night");
        SystemClock.ms += R930Spo2.SETTLE;
        new R930Spo2(R930Spo2.WANT).run();
        Handler.step(9);
        ok("not signed in: sleep waits only until Fitbit has settled, goes without oxygen",
                w && h.data.size() == 1 && h.data.get(0).length == 1
                        && h.data.get(0)[0].metricData.dataType == 65539 && is("m.sent"));
        put("m2", R);
        R930Auto.check();
        Handler.step(9);
        ok("and from then on at once", h.data.size() == 2 && is("m2.sent"));
        fresh();
        put("o", R);
        for (int t : new int[] {65539, 65540}) {
            R930Spo2.started(new int[] {t});
            Handler.step(9);
            SystemClock.ms += 60000;
        }
        w = h.data.isEmpty();
        R930Spo2.started(new int[] {65538});
        Handler.step(9);
        ok("asked one by one after a start: the night goes once, complete",
                w && h.data.size() == 1 && h.data.get(0).length == 2);
        fresh();
        R930Spo2.started(BOTH);
        Handler.step(9);
        restart();
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        ok("after a restart the earlier wish counts", want() == 7);
        SystemClock.ms += R930Spo2.SETTLE;
        new R930Spo2(R930Spo2.WANT).run();
        ok("until Fitbit has settled without it", want() == 2);
        fresh();
        R930Spo2.started(BOTH);
        Handler.step(9);
        restart();
        R930Spo2.stopped(new int[] {65538});
        Handler.step(9);
        ok("a stop right after a restart counts at once", want() == 6);
        fresh();
        R930Spo2.started(BOTH);
        Handler.step(9);
        R930Spo2.stopped(new int[] {65539});
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        ok("stopped and started again", want() == 7);
        fresh();
        Files.write(new File(d, "want").toPath(), new byte[0]);
        R930Spo2.started(new int[] {65539});
        Handler.step(9);
        ok("empty file is replaced", want() == 2);
        if (z.length > 3) {
            fresh();
            byte[] l = Files.readAllBytes(Paths.get(z[3]));
            put("last", l);
            R930Spo2.started(BOTH);
            Handler.step(9);
            StringBuilder q = new StringBuilder();
            if (!h.data.isEmpty())
                for (DataUpdate x : h.data.get(0))
                    q.append(x.metricData.dataType + ":"
                            + x.metricData.metricValue.byteArrayValue.length + " ");
            ok("night of 28 December, as the watch sent it: " + q,
                    q.toString().equals("65539:15511 65538:2869 65540:1194 "));
        }
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}

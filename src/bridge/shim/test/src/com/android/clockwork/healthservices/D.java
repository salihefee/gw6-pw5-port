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
 * Zone minutes, cardio load, settings, profile, skin temperature: java D <a night's recording>.
 * The calculations themselves: test/pixel.py.
 */
public class D {
    static int n, bad;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
    }
    static File dir;
    static R930Day d;
    static List<R930Day.Out> o = new ArrayList<>();
    static long OFF = 1700000000000L;
    static int walked; /* the driver's running total */
    static R930Day day() {
        R930Day x = new R930Day();
        x.counting(0);
        walked = 0;
        o.clear();
        return x;
    }
    static DataUpdate[] v(int type, long t, double x, int acc) {
        return new DataUpdate[] {C.u(type, t - OFF, (int) x, (float) x, acc)};
    }
    static void run(long from, int secs, double hr, int acc, int perMin) {
        for (int i = 0; i < secs; i++) {
            long t = from + i * 1000L;
            d.heard(v(20482, t, hr, acc), OFF);
            if (perMin > 0 && i % 30 == 29)
                d.heard(v(1, t + 500, walked += perMin / 2, 0), OFF);
            o.addAll(d.take());
        }
    }
    static int sum(int type) {
        int s = 0;
        for (R930Day.Out x : o)
            if (x.type == type)
                s += type == 65537 ? x.message[1] : 1;
        return s;
    }
    static float tot() {
        for (int i = o.size(); i-- > 0;)
            if (o.get(i).type == 65545)
                return ByteBuffer.wrap(o.get(i).message).order(ByteOrder.LITTLE_ENDIAN).getFloat(6);
        return -1;
    }
    static byte[] cfg(int... a) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < a.length; i++) {
            b.write(i + 1 << 3);
            R930Heart.varint(b, a[i]);
        }
        return b.toByteArray();
    }
    static byte[] pkt(int c, float skin, float room, int acc, int debug) {
        int z = debug == 0 ? 9 : 64;
        ByteBuffer b = ByteBuffer.allocate(7 + c * z).order(ByteOrder.LITTLE_ENDIAN);
        b.put(3, (byte) 2).put(5, (byte) debug).put(6, (byte) c);
        for (int i = 0; i < c; i++) {
            b.putFloat(7 + i * z, room)
                    .putFloat(11 + i * z, skin + i * .01f)
                    .put(15 + i * z, (byte) acc);
        }
        return b.array();
    }
    static byte[] rec(int t, long w, byte[] p) {
        return ByteBuffer.allocate(12 + p.length)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'D')
                .put((byte) t)
                .putShort((short) p.length)
                .putLong(w)
                .put(p)
                .array();
    }
    public static void main(String[] z) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT-3"));
        dir = Files.createTempDirectory("r930d").toFile();
        R930Day.sDir = dir;
        File f = new File(dir, "day.txt"), p = new File(dir, "profile");
        long B = 1798401600000L - 1798401600000L % 3600000;
        d = day();
        run(B, 1260, 70, 5, 0);
        ok("resting: nothing", o.isEmpty());
        d = day();
        run(B, 1260, 115, 5, 110);
        ok("20 min walk at 115: 20 zone minutes and load every minute, " + sum(65537) + " "
                        + sum(65545),
                sum(65537) == 20 && sum(65545) >= 18 && sum(65545) <= 20);
        byte[] m = o.get(0).message;
        ok("zone message 1,1,0,0", Arrays.equals(m, new byte[] {8, 1, 16, 1, 24, 0, 32, 0}));
        ok("time is the last second of the minute", o.get(0).at == B + 59000);
        d = day();
        run(B, 1260, 115, 5, 0);
        ok("115 without a step: zone minutes, no load", sum(65537) == 20 && sum(65545) == 0);
        d = day();
        run(B, 1260, 160, 5, 0);
        run(B + 1260000, 600, 62, 5, 0);
        ok("160 without a step: double minutes and load", sum(65537) == 42 && sum(65545) >= 14);
        d = day();
        run(B, 1260, 115, 2, 110);
        ok("doubtful heart rate: no zone minutes", sum(65537) == 0);
        d = day();
        run(B, 1260, 150, 1, 110);
        ok("off the wrist: nothing", o.isEmpty());
        d = day();
        run(B, 1260, 0, 5, 110);
        ok("zero is no heart rate", o.isEmpty());
        d = day();
        for (int i = 0; i < 1260; i++)
            for (int k = 0; k < 2; k++) d.heard(v(20482, B + i * 1000L, 115, 5), OFF);
        ok("every value twice: the same", d.take().size() == 20);
        d = day();
        List<DataUpdate> l = new ArrayList<>();
        for (int i = 0; i < 1260; i++) l.add(v(20482, B + i * 1000L, 115, 5)[0]);
        d.heard(l.toArray(new DataUpdate[0]), OFF);
        o.addAll(d.take());
        ok("20 minutes in one delivery: the same, with their own times",
                o.size() == 20 && o.get(19).at == B + 19 * 60000 + 59000);
        d = day();
        run(B, 600, 115, 5, 110);
        int a = o.size();
        run(B + 7200000, 60, 70, 5, 0);
        int c = o.size();
        run(B + 7260000, 600, 70, 5, 0);
        ok("two hours without values: nothing invented (" + a + " " + c + " " + o.size() + ")",
                o.size() - a <= 3);
        d = day();
        run(B, 600, 115, 5, 110);
        OFF += 3600000;
        run(B + 4200000, 600, 115, 5, 110);
        OFF -= 3600000;
        ok("clock set an hour on: goes on, " + sum(65537), sum(65537) >= 17 && sum(65537) <= 19);
        long mid = java.time.LocalDate.of(2026, 12, 28)
                           .atStartOfDay(java.time.ZoneId.systemDefault())
                           .toInstant()
                           .toEpochMilli();
        d = day();
        run(mid - 1200000, 2400, 150, 5, 110);
        float top = 0, first = -1;
        long last = 0;
        for (R930Day.Out x : o)
            if (x.type == 65545) {
                float t = ByteBuffer.wrap(x.message).order(ByteOrder.LITTLE_ENDIAN).getFloat(6);
                if (x.at < mid) {
                    top = t;
                    last = x.at;
                } else if (first < 0)
                    first = t;
            }
        ok("the day's load starts again at midnight: " + top + " then " + first,
                top > 20 && first > 0 && first < 5 && last == mid - 1000);
        d = day();
        run(B, 1260, 150, 5, 110);
        d.save();
        float t1 = tot();
        String s = new String(Files.readAllBytes(f.toPath()));
        d = day();
        run(B + 1260000, 300, 150, 5, 110);
        ok("the day's load goes on after a restart: " + t1 + " then " + tot(), tot() > t1);
        System.out.println("   " + s);
        for (String x : new String[] {"", "x", "1 2 3", "108 137 173 60 35 0 - NaN",
                     "0 0 0 0 0 0 - 0", "108 137 173 60 35 0 2026-12-27 1e99",
                     "108 137 173 200 35 0 - 1", "99999999999 1 1 1 1 1 1 1"}) {
            Files.write(f.toPath(), x.getBytes());
            d = day();
            d.load();
            if (d.fat != 108 || d.rest != 60 || d.total != 0)
                ok("damaged state file: " + x, false);
        }
        ok("damaged state files give the chip's defaults", true);
        f.delete();
        d = day();
        ok("zone limits",
                d.configure(1, cfg(110, 135, 166)) && d.fat == 110 && d.cardio == 135
                        && d.peak == 166);
        ok("resting heart rate", d.configure(3, cfg(52)) && d.rest == 52);
        ok("other settings left alone", !d.configure(8, cfg(1)) && !d.configure(2, cfg(1, 2, 3)));
        ok("bad settings refused",
                !d.configure(1, cfg(0, 0, 0)) && !d.configure(1, cfg(170, 135, 110))
                        && !d.configure(1, null) && !d.configure(1, new byte[0])
                        && !d.configure(1, new byte[] {8})
                        && !d.configure(1, new byte[] {8, -1, -1}) && !d.configure(3, cfg(0))
                        && !d.configure(3, cfg(250)) && !d.configure(3, new byte[] {10, 1, 1})
                        && d.fat == 110 && d.rest == 52);
        ok("profile",
                d.profile(180.4f, 79.6f, 30, 0) && d.male && d.age == 30
                        && Arrays.equals(Files.readAllBytes(p.toPath()),
                                new byte[] {(byte) 180, 80, 30, 1}));
        ok("female, and not given",
                d.profile(165, 60, 41, 1) && !d.male && Files.readAllBytes(p.toPath())[3] == 2
                        && d.profile(165, 60, 41, 2) && !d.male);
        ok("bad profile refused",
                !d.profile(0, 0, 0, 0) && !d.profile(Float.NaN, 60, 30, 0)
                        && !d.profile(180, 80, 200, 0) && !d.profile(1.8f, 80, 30, 0)
                        && d.age == 41);
        d.save();
        d = day();
        d.load();
        ok("settings come back", d.fat == 110 && d.rest == 52 && d.age == 41 && !d.male);
        // the driver's step value is a running total
        d = day();
        d.deaf();
        walked = 5000;
        run(B, 1260, 115, 5, 6);
        ok("5000 steps before, 3 every half minute: not walking, no load", sum(65545) == 0);
        d = day();
        d.deaf();
        walked = 5000;
        run(B, 1260, 115, 5, 110);
        ok("5000 steps before, then walking: load, " + sum(65545),
                sum(65545) >= 17 && sum(65545) <= 20);
        d = day();
        run(B, 600, 115, 5, 110);
        int l1 = sum(65545);
        walked = 0;
        run(B + 600000, 660, 115, 5, 110);
        ok("driver starts counting again: goes on, " + l1 + " " + sum(65545), sum(65545) - l1 >= 9);
        d = day();
        run(B, 600, 115, 5, 110);
        run(B + 600000, 1260, 115, 5, 6);
        int l2 = sum(65545);
        d = day();
        run(B, 600, 115, 5, 110);
        walked = 0;
        run(B + 600000, 1260, 115, 5, 6);
        ok("starts again and stands still: stops as without a new start, " + l2 + " " + sum(65545),
                l2 <= 12 && sum(65545) == l2);
        d = day();
        run(B, 600, 115, 5, 110);
        d.deaf();
        walked += 3000;
        run(B + 600000, 1260, 115, 5, 6);
        ok("steps while nobody listened are not added to the next minute, " + sum(65545),
                sum(65545) == l2);
        {
            R930Steps q1 = new R930Steps();
            int a0 = q1.since(1000, 700), a1 = q1.since(2000, 703), a2 = q1.since(3000, 703),
                a3 = q1.since(2500, 710), a4 = q1.since(4000, 5);
            ok("first unknown 0, difference, repeated 0, late 0, new start",
                    a0 == 0 && a1 == 3 && a2 == 0 && a3 == 0 && a4 == 5 && q1.before == 3000);
            q1.forget();
            q1.started(10000);
            int b0 = q1.since(20000, 16);
            q1.forget();
            q1.started(30000);
            int b1 = q1.since(40000, 4000), b2 = q1.since(41000, 4002);
            q1.started(42000);
            int b3 = q1.since(43000, 4005);
            ok("first after a start counts if it can be true, asked twice changes nothing",
                    b0 == 16 && b1 == 0 && b2 == 2 && b3 == 3);
        }
        // movement measured
        for (int sg : new int[] {255, 89, 0}) {
            d = day();
            d.sensing(true);
            for (int i = 0; i < 1500; i++) {
                long x = B + i * 1000L;
                d.heard(v(20482, x, 115, 5), OFF);
                if (i % 51 == 50)
                    d.motion(x - OFF, sg);
                if (i % 30 == 29)
                    d.heard(v(1, x + 500, walked += 40, 0), OFF);
                o.addAll(d.take());
            }
            int a1 = sum(65537), a2 = sum(65545);
            ok("measured strength " + sg + ": " + a1 + " zone minutes, load in " + a2 + " minutes",
                    sg == 0 ? a1 <= 1 && a2 <= 2
                            : sg == 89 ? a1 >= 22 && a2 <= 2
                                       : a1 >= 22 && a2 >= 21);
        }
        d = day();
        d.sensing(true);
        run(B, 1260, 115, 5, 110);
        ok("sensor on but silent: steps decide after 5 minutes, " + sum(65537) + " " + sum(65545),
                sum(65537) >= 15 && sum(65545) >= 14);
        d = day();
        run(B, 60, 70, 5, 0);
        boolean w1 = d.want();
        run(B + 60000, 60, 115, 5, 0);
        boolean w2 = d.want();
        run(B + 120000, 100, 70, 5, 0);
        boolean w3 = d.want();
        run(B + 220000, 100, 70, 5, 0);
        ok("accelerometer wanted only near the range, off after 3 minutes",
                !w1 && w2 && w3 && !d.want());
        d = day();
        run(B, 60, 115, 5, 0);
        d.motion(B - OFF + 400000, 99);
        boolean w5 = d.want();
        d.motion(B - OFF + 800000, 99);
        ok("no heart rate for 7 minutes: still on, 12 minutes: off", w5 && !d.want());
        {
            R930Move a3 = new R930Move(), b3 = new R930Move();
            int s1 = -1, s2 = -1;
            Random rr = new Random(1);
            for (int i = 0; i < 4096; i++) {
                int x = (int) (8192 * (1 + .15 * Math.sin(i * .6)));
                int r1 = a3.push(0, 0, x);
                if (i % 700 == 699)
                    b3.gap();
                int r2 = b3.push(0, 0, x);
                if (r1 >= 0)
                    s1 = r1;
                if (r2 >= 0)
                    s2 = r2;
            }
            ok("lost values change the strength little: " + s1 + " " + s2,
                    Math.abs(s1 - s2) <= 2 && s1 > 90);
        }
        // the screen is off: the chip hands over heart rate every 10 minutes; steps come live, or
        // with the heart rate but after it
        for (int hr : new int[] {70, 115, 160})
            for (int walk : new int[] {0, 110}) {
                int[][] g = new int[4][];
                for (int mode = 0; mode < 4; mode++) {
                    d = day();
                    List<DataUpdate> hb = new ArrayList<>(), sb = new ArrayList<>();
                    boolean on = false;
                    for (int i = 0; i < 4200; i++) {
                        long x = B + i * 1000L;
                        int v = i < 1800 ? hr : 62;
                        DataUpdate ha = v(20482, x, v, 5)[0],
                                   st1 = walk > 0 && i < 1800 && i % 30 == 29
                                ? v(1, x + 500, walked += walk / 2, 0)[0]
                                : null;
                        if (mode == 0) {
                            d.heard(new DataUpdate[] {ha}, OFF);
                            if (st1 != null)
                                d.heard(new DataUpdate[] {st1}, OFF);
                        } else {
                            hb.add(ha);
                            if (st1 != null) {
                                if (mode == 1)
                                    d.heard(new DataUpdate[] {st1}, OFF);
                                else
                                    sb.add(st1);
                            }
                            if (i % 600 == 599) {
                                if (mode == 3) {
                                    hb.addAll(sb);
                                    sb.clear();
                                }
                                d.heard(hb.toArray(new DataUpdate[0]), OFF);
                                hb.clear();
                                if (!sb.isEmpty())
                                    d.heard(sb.toArray(new DataUpdate[0]), OFF);
                                sb.clear();
                            }
                        }
                        if (d.want() != on) {
                            on = d.want();
                            d.sensing(on);
                        }
                        if (on && i % 51 == 50)
                            d.motion(x - OFF, walk > 0 && i < 1800 ? 200 : 0);
                        o.addAll(d.take());
                    }
                    g[mode] = new int[] {sum(65537), sum(65545)};
                }
                String tt = "";
                boolean same = true;
                for (int[] q : g) {
                    tt += " " + q[0] + "/" + q[1];
                    same &= Math.abs(q[1] - g[0][1]) <= 2
                            && (q[0] == g[0][0] || hr != 70 && walk == 0);
                }
                ok("collected heart rate, " + hr + (walk > 0 ? " walking" : " still")
                                + ": live and three ways of collecting (zone minutes/load)" + tt,
                        same);
            }
        // through the shim
        Handler.hold = true;
        Handler.q.clear();
        HealthService h = new HealthService();
        R930Spo2.attach(h);
        R930Spo2.sWanted = 0;
        R930Auto.sDir = dir;
        R930Day q = R930Day.live;
        q.loaded = true;
        SystemClock.ms = 5000000;
        long w = System.currentTimeMillis() - SystemClock.ms,
             st = (w + SystemClock.ms) / 60000 * 60000 - 600000;
        Runnable feed = () -> {
            q.take();
            for (int i = 0; i < 200; i++)
                h.onDataUpdate(new DataUpdate[] {C.u(20482, st + i * 1000L - w, 0, 150, 5)});
            Handler.step(99);
        };
        feed.run();
        long k = h.data.stream().filter(x -> x[0].metricData.dataType == 65537).count();
        ok("nothing while Fitbit has not asked", k == 0);
        R930Spo2.started(new int[] {65537});
        for (int i = 0; i < 200; i++)
            h.onDataUpdate(new DataUpdate[] {C.u(20482, st + 300000 + i * 1000L - w, 0, 150, 5)});
        Handler.step(99);
        k = h.data.stream()
                    .flatMap(Arrays::stream)
                    .filter(x
                            -> x.metricData.dataType == 65537 && x.metricData.metricValue.type == 2
                                    && x.metricData.metricValue.byteArrayValue.length == 8)
                    .count();
        ok("zone minutes reach Google's service: " + k, k == 3);
        ok("heart rate itself still arrives",
                h.data.stream().filter(x -> x[0].metricData.dataType == 20482).count() == 400);
        {
            ok("accelerometer started by the shim",
                    android.hardware.SensorManager.on != null
                            && android.hardware.SensorManager.starts == 1);
            android.hardware.SensorEvent e = new android.hardware.SensorEvent();
            long n0 = (st - w + 500000) * 1000000L;
            int c0 = 0;
            for (int i = 0; i < 2100 * 5; i++) {
                e.timestamp = n0 + i * 10000000L;
                e.values[2] = (float) (9.8 * (1 + .25 * Math.sin(i * .12)));
                android.hardware.SensorManager.on.onSensorChanged(e);
            }
            java.lang.reflect.Field fl = R930Day.class.getDeclaredField("moves");
            fl.setAccessible(true);
            List<long[]> mv = (List<long[]>) fl.get(q);
            ok("100 values a second are thinned to 20: one result, strength "
                            + (mv.isEmpty() ? -1 : mv.get(0)[1]),
                    mv.size() == 1 && mv.get(0)[1] > 90);
            Handler.step(99);
        }
        R930Spo2.stopped(new int[] {65537});
        ok("stop", !R930Spo2.dayOn());
        R930Spo2.started(new int[] {65545});
        SystemProperties.v = "0";
        ok("off switch", !R930Spo2.dayOn());
        h.onDataUpdate(new DataUpdate[] {C.u(20482, st + 900000L - w, 0, 150, 5)});
        Handler.step(99);
        ok("off switch stops the accelerometer too", android.hardware.SensorManager.on == null);
        SystemProperties.v = "";
        R930Spo2.configured(1, cfg(100, 120, 140));
        R930Spo2.configured(3, null);
        R930Spo2.profile(170, 70, 33, (byte) 0);
        Handler.step(9);
        ok("settings through the hooks, kept in the file",
                q.fat == 100 && q.age == 33 && q.male && f.isFile());
        // skin temperature inside a night
        byte[] R = Files.readAllBytes(Paths.get(z[0]));
        long w0 = ByteBuffer.wrap(R).order(ByteOrder.LITTLE_ENDIAN).getLong(4);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(R);
        for (int i = 1; i <= 30; i++)
            b.write(rec(50, w0 + i * 600000L, pkt(10, 33.2f, 30.1f, 0, i % 2)));
        R930Auto.Night g = new R930Auto.Night(b.toByteArray(), System.currentTimeMillis()),
                       g0 = new R930Auto.Night(R, System.currentTimeMillis());
        ok("300 readings, " + g.warm.length + " bytes",
                g.readings == 300 && g.types()[g.types().length - 1] == 65540
                        && g.messages()[g.messages().length - 1] == g.warm
                        && g.types().length == g0.types().length + 1);
        ok("sleep and oxygen unchanged",
                Arrays.equals(g.oxygen, g0.oxygen) && Arrays.equals(g.sleep.get(0), g0.sleep.get(0))
                        && g0.warm.length == 0);
        ByteBuffer y = ByteBuffer.wrap(g.warm);
        String hx = "";
        for (int i = 0; i < 40; i++) hx += String.format("%02x", y.get(i));
        System.out.println("   " + hx);
        ok("container 292, type 13, 21 bytes, 40 records",
                hx.substring(6).startsWith("08a402100d18152028"));
        b.reset();
        for (int i = 1; i <= 5; i++) {
            b.write(rec(50, w0 + i * 600000L, pkt(10, 33, 30, -1, 0)));
            b.write(rec(50, w0 + i * 600000L, pkt(10, Float.NaN, 30, 0, 0)));
            b.write(rec(50, w0 + i * 600000L, pkt(10, 5, 30, 0, 0)));
            b.write(rec(50, w0 + i * 600000L, Arrays.copyOf(pkt(10, 33, 30, 0, 0), 3)));
        }
        g = new R930Auto.Night(b.toByteArray(), System.currentTimeMillis());
        ok("errors, no number, cold, cut: no readings",
                g.readings == 0 && g.warm.length == 0 && g.types().length == 0);
        b.reset();
        for (int i = 1; i <= 20; i++)
            if (i != 8 && i != 9)
                b.write(rec(50, w0 + i * 60000L, pkt(1, 33, 30, 0, 0)));
        g = new R930Auto.Night(b.toByteArray(), System.currentTimeMillis());
        ok("two minutes missing: a new record begins",
                g.readings == 18 && g.warm.length > 4 * 21 && g.warm.length < 4 * 21 + 30);
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
}

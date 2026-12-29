// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
/** The heat limit, through the real R930State. java B <new dir> */
public class B {
    static int n, bad;
    static Path d;
    static String cpu, gpu;
    static final String
            CT = "200000 300000 400000 533000 667000 800000 1000000 1200000 1300000 1400000 \n",
            GT = "178000 267000 334000 400000 533000 667000  \n";
    static String rd(String f) {
        try {
            return new String(Files.readAllBytes(d.resolve(f))).trim();
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }
    static void put(String f, String s) throws Exception {
        Files.write(d.resolve(f), s.getBytes());
    }
    /**
     * A driver file takes a number and shows that number; an ordinary file would keep the tail of
     * a longer one.
     */
    static String val(String f) {
        String s = rd(f);
        return s;
    }
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
        if (!b)
            System.out.println("   cpu " + rd("cpu") + " gpu " + rd("gpu") + " log " + Log.all);
    }
    /**
     * Android's heat service and the screen's part of it, with the numbers of our display file:
     * only this type and this name count, only a new level is passed on.
     */
    public static class Thermal {
        final Map<String, Temperature> map = new HashMap<>();
        final List<Integer> seen = new ArrayList<>();
        final Map<Integer, Float> cap = new TreeMap<>();
        String name;
        boolean broken;
        final IBinder binder = new IBinder() {
            @Override
            public String toString() {
                return "thermal " + map;
            }
        };
        Thermal(String xml) throws Exception {
            var x = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                            .newDocumentBuilder()
                            .parse(new java.io.File(xml));
            var s = (org.w3c.dom.Element) x.getElementsByTagName("tempSensor").item(0);
            ok("display file: Android would listen to the type DISPLAY",
                    s.getElementsByTagName("type").item(0).getTextContent().equals("DISPLAY"));
            name = s.getElementsByTagName("name").item(0).getTextContent();
            var l = x.getElementsByTagName("brightnessThrottlingPoint");
            for (int i = 0; i < l.getLength(); i++) {
                var e = (org.w3c.dom.Element) l.item(i);
                cap.put(List.of("none", "light", "moderate")
                                .indexOf(e.getElementsByTagName("thermalStatus")
                                                .item(0)
                                                .getTextContent()),
                        Float.parseFloat(
                                e.getElementsByTagName("brightness").item(0).getTextContent()));
            }
        }
        public final void onTemperatureChanged(Temperature t, boolean send) {
            if (broken)
                throw new IllegalStateException("test");
            Temperature old = map.put(t.name, t);
            if ((old == null || old.status != t.status) && t.type == Temperature.TYPE_DISPLAY
                    && t.name.equals(name))
                seen.add(t.status);
        }
        /** The panel's step for full brightness, as the lights driver makes it. */
        int panel() {
            float f = 1;
            int now = seen.isEmpty() ? 0 : seen.get(seen.size() - 1);
            for (var e : cap.entrySet())
                if (e.getKey() <= now)
                    f = e.getValue();
            int a = Math.round(1 + f * 254);
            return a <= 212 ? (a * 255 + 106) / 212 : 255 + (a - 212) * 8;
        }
    }
    static Thermal th;
    static void look(int t) throws Exception {
        ap(t);
        Handler.forward(10000);
    }
    static void screen(String xml) throws Exception {
        files();
        th = new Thermal(xml);
        ServiceManager.thermal = th.binder;
        boot(365, 9000000);
        Handler.forward(300000);
        look(389);
        ok("screen: 38.9 leaves it at 599", th.panel() == 599 && th.seen.isEmpty());
        look(390);
        ok("39.0: at most step 489, and not much below", th.panel() <= 489 && th.panel() > 481);
        look(409);
        look(351);
        look(350);
        ok("40.9 and down to 35.0: stays", th.seen.equals(List.of(1)));
        look(349);
        ok("34.9: free", th.panel() == 599);
        look(410);
        ok("41.0 at once: at most step 369, and not much below",
                th.panel() <= 369 && th.panel() > 361 && th.seen.equals(List.of(1, 0, 2)));
        look(370);
        ok("37.0: stays", th.panel() <= 369);
        look(369);
        ok("36.9: one step up", th.panel() > 481 && th.panel() <= 489);
        look(410);
        look(340);
        ok("41.0 and then 34.0: free at once", th.panel() == 599);
        look(395);
        bat(340);
        int r = Handler.ran;
        look(360);
        ok("battery cool, screen still limited: goes on looking", Handler.ran > r);
        ap(-1);
        Files.delete(d.resolve("ap"));
        Handler.forward(20000);
        ok("sensor gone: stays", th.panel() <= 489);
        look(330);
        r = Handler.ran;
        Handler.forward(3600000);
        ok("free, then nothing runs", th.panel() == 599 && Handler.ran == r);
        ok("processor and graphics were left alone below 43.0", full());
        // Samsung's own rule, step for step, against ours
        Random z = new Random(1);
        int[] trig = {370, 390, 410}, rel = {330, 350, 370};
        int cur = 0, last = -999, ours = 0, wrong = 0;
        for (int i = 0; i < 2000000; i++) {
            int t = 300 + z.nextInt(160);
            if (i % 3 != 0 && last > 0)
                t = Math.max(300, last + z.nextInt(9) - 4);
            if (t > last && cur < 2) {
                int k = 3;
                do k--;
                while (k > cur && t < trig[k]);
                cur = k;
            } else if (t < last && cur > 0) {
                int k = cur;
                while (k > 0 && t < rel[k]) k--;
                cur = k;
            }
            last = t;
            ours = R930Heat.level(ours, t);
            if (ours != cur)
                wrong++;
        }
        ok("two million readings: same level as Samsung's findIndex()", wrong == 0);
        boot(380, 9000000);
        Handler.forward(300000);
        look(400);
        th.broken = true;
        look(330);
        ok("freeing fails: no crash, tried again", th.panel() <= 489 && !Handler.later.isEmpty());
        th.broken = false;
        Handler.forward(10000);
        ok("and works the next time", th.panel() == 599);
        ServiceManager.thermal = null;
        look(440);
        ok("no heat service: no crash, the processor is limited all the same", slow());
        look(330);
        ok("and freed", full());
    }
    static boolean slow() {
        return val("cpu").equals("1000000") && val("gpu").startsWith("267000");
    }
    static boolean full() {
        return val("cpu").equals("1400000") && val("gpu").startsWith("667000");
    }
    static void ap(int t) throws Exception {
        put("ap", t + "\n");
    }
    static void bat(int t) {
        Context.one.send(new Intent(Intent.ACTION_BATTERY_CHANGED)
                        .put("level", 50)
                        .put("plugged", 0)
                        .put("temperature", t));
        Handler.run();
    }
    static void boot(int t, long up) throws Exception {
        Field s = R930State.class.getDeclaredField("sState");
        s.setAccessible(true);
        s.set(null, null);
        Handler.q.clear();
        Handler.later.clear();
        Handler.ran = 0;
        Log.all.clear();
        Context.one = new Context();
        SystemClock.ms = up;
        Context.one.sticky.put(Intent.ACTION_BATTERY_CHANGED,
                new Intent(Intent.ACTION_BATTERY_CHANGED)
                        .put("level", 50)
                        .put("plugged", 0)
                        .put("temperature", t));
        R930State.start();
        Handler.run();
    }
    static void files() throws Exception {
        d = Files.createTempDirectory(Paths.get(base), "h");
        put("cpu", "1400000\n");
        put("gpu", "667000\n");
        put("ct", CT);
        put("gt", GT);
        ap(330);
        put("count", "48160\n");
        put("node", "");
        R930Heat.sTemp = d + "/ap";
        R930Heat.sCpu = d + "/cpu";
        R930Heat.sGpu = d + "/gpu";
        R930Heat.sCpuTable = d + "/ct";
        R930Heat.sGpuTable = d + "/gt";
        R930Age.sFile = d + "/count";
        R930Age.sNode = d + "/node";
    }
    static String base;
    public static void main(String[] z) throws Exception {
        base = z[0];
        Files.createDirectories(Paths.get(base));
        files();
        boot(330, 20000);
        Handler.forward(3600000);
        ok("cool battery: nothing runs in an hour",
                Handler.ran == 0 && Handler.later.isEmpty() && full());
        for (int t : new int[] {310, 350, 364}) bat(t);
        Handler.forward(3600000);
        ok("36.4: still nothing", Handler.ran == 0);
        ap(429);
        bat(380);
        Handler.forward(60000);
        ok("battery 38.0: looks every 10 s; 42.9 does not limit",
                Handler.ran >= 6 && Handler.ran <= 7 && full());
        bat(385);
        bat(390);
        bat(395);
        int r = Handler.ran;
        Handler.forward(60000);
        ok("more reports do not start more timers", Handler.ran - r == 6);
        ap(430);
        Handler.forward(10000);
        ok("43.0: 1.0 GHz and 267 MHz", slow());
        ap(466);
        Handler.forward(60000);
        ap(400);
        Handler.forward(60000);
        ok("40.0: still limited", slow());
        put("cpu", "1400000\n");
        ap(410);
        Handler.forward(10000);
        ok("41.0, value changed by someone else: not a new trigger, Samsung's rule",
                !Log.all.isEmpty());
        ap(431);
        Handler.forward(10000);
        ok("hot and value changed by someone else: limited again", slow());
        bat(370);
        ap(405);
        r = Handler.ran;
        Handler.forward(30000);
        ok("battery cooler, still limited: goes on looking", Handler.ran - r == 3 && slow());
        ap(399);
        Handler.forward(10000);
        ok("39.9: full speed", full());
        ap(349);
        bat(364);
        Handler.forward(10000);
        r = Handler.ran;
        Handler.forward(3600000);
        ok("then nothing runs any more", Handler.ran == r && Handler.later.isEmpty());
        ok("two lines in the log, not one per look",
                Log.all.stream().filter(x -> x.contains("heat") && !x.contains("screen")).count()
                        == 2);
        files();
        ap(450);
        boot(440, 20000);
        Handler.forward(299000);
        ok("hot at start: not in the first 5 minutes", full());
        Handler.forward(2000);
        ok("limited after them", slow());
        boot(440, 9000000);
        Handler.forward(0);
        ok("restart of the interface while limited: stays", slow());
        ap(390);
        Handler.forward(10000);
        ok("and is taken back", full());
        files();
        put("cpu", "1000000\n");
        put("gpu", "267000\n");
        ap(350);
        boot(340, 9000000);
        Handler.forward(0);
        ok("restart, cool by now: full speed at once", full());
        Handler.forward(3600000);
        ok("nothing runs after that", Handler.later.isEmpty());
        files();
        ap(450);
        bat0();
        put("ap", "");
        Handler.forward(60000);
        ok("sensor empty: stays limited", slow());
        Files.delete(d.resolve("ap"));
        Handler.forward(60000);
        ok("sensor gone: stays limited", slow());
        ap(380);
        Handler.forward(10000);
        ok("sensor back: full speed", full());
        files();
        Files.delete(d.resolve("gt"));
        ap(450);
        bat0();
        ok("limited", slow());
        ap(380);
        Handler.forward(10000);
        ok("one table missing: the other is freed, tried again",
                val("cpu").equals("1400000") && val("gpu").startsWith("267000")
                        && !Handler.later.isEmpty());
        put("gt", GT);
        Handler.forward(10000);
        ok("table back: both free", full());
        files();
        d.resolve("gpu").toFile().setWritable(false);
        ap(450);
        bat0();
        ok("graphics refuses: processor limited all the same, no crash",
                val("cpu").equals("1000000")
                        && Log.all.stream().anyMatch(x -> x.contains("not complete")));
        files();
        boot(330, 9000000);
        Context.one.send(new Intent(Intent.ACTION_BATTERY_CHANGED).put("level", 49));
        Handler.forward(60000);
        ok("report without a temperature: nothing", Handler.ran == 0);
        screen(z[1]);
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
    static void bat0() throws Exception {
        boot(400, 9000000);
        Handler.forward(300000);
    }
}

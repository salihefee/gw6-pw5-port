// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.content.*;
import android.os.*;
import android.util.Log;
import com.android.server.LocalServices;
import java.io.File;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
/** Battery Saver and Bedtime from the mode service, and the battery's age. java A <new dir> */
public class A {
    static int n, bad;
    static Path d, f, k;
    static Context c;
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
        if (!b)
            System.out.println("   file " + rd(f) + " node " + rd(k) + " state "
                    + SystemProperties.all + " log " + Log.all);
    }
    static String rd(Path p) {
        try {
            return new String(Files.readAllBytes(p));
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }
    static String st() {
        List<String> a = SystemProperties.all;
        return a.isEmpty() ? null : a.get(a.size() - 1);
    }
    /**
     * As Pixel's: values are reported at once if it is up, else at init; the saver is not in force
     * on the charger, Bedtime is.
     */
    static class Modes implements WearModeManagerInternal {
        Map<String, Runnable> l = new LinkedHashMap<>();
        Map<String, Object> was = new HashMap<>();
        boolean up, saver, bed, plug;
        int added;
        String refuse = "";
        Object val(String id) {
            return id.equals("battery_saver") ? (Object) (saver && !plug) : (Object) bed;
        }
        public <T> void addActiveStateChangeListener(String id, Executor e, Consumer<T> x) {
            if (id.equals(refuse))
                throw new IllegalArgumentException(id);
            if (!id.equals("battery_saver") && !id.equals("bedtime_mode"))
                throw new RuntimeException(id);
            added++;
            l.put(id, () -> {
                Object v = val(id);
                if (!v.equals(was.put(id, v)))
                    e.execute(() -> x.accept((T) v));
            });
            if (up)
                l.get(id).run();
        }
        void go() {
            if (up)
                l.values().forEach(Runnable::run);
            Handler.run();
        }
        void init() {
            up = true;
            go();
        }
    }
    static void restart() throws Exception {
        Field s = R930State.class.getDeclaredField("sState");
        s.setAccessible(true);
        s.set(null, null);
        Handler.q.clear();
        SystemProperties.all.clear();
        Log.all.clear();
        Context.one = c = new Context();
        LocalServices.s = null;
        LocalServices.fail = false;
        FileUtils.last = null;
    }
    static void fresh(String file) throws Exception {
        restart();
        d = Files.createTempDirectory(base, "a");
        f = d.resolve("count");
        k = d.resolve("node");
        if (file != null)
            Files.write(f, file.getBytes());
        Files.write(k, new byte[0]);
        R930Age.sFile = f.toString();
        R930Age.sNode = k.toString();
    }
    static Path base;
    static void bat(int level, int plugged) {
        c.send(new Intent(Intent.ACTION_BATTERY_CHANGED)
                        .put("level", level)
                        .put("plugged", plugged));
        Handler.run();
    }
    static void boot(int level) {
        c.sticky.put(Intent.ACTION_BATTERY_CHANGED,
                new Intent(Intent.ACTION_BATTERY_CHANGED).put("level", level).put("plugged", 0));
        R930State.start();
        Handler.run();
    }
    static void down() {
        c.send(new Intent(Intent.ACTION_SHUTDOWN));
        Handler.run();
    }
    static boolean err(String s) {
        return Log.all.stream().anyMatch(x -> x.startsWith("E " + s));
    }
    public static void main(String[] z) throws Exception {
        base = Paths.get(z[0]);
        Files.createDirectories(base);
        modes();
        age();
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
    static String bezel(int times) {
        java.util.List<String> b = SystemProperties.bezel;
        return b.size() == times ? b.get(times - 1) : b.toString();
    }
    static void modes() throws Exception {
        fresh("48160\n");
        SystemProperties.bezel.clear();
        Modes m = new Modes();
        boot(80);
        ok("driver reached before the mode service is there: rest published, both 0",
                st().equals("0 0 1 0 0 1"));
        R930State.phase(100);
        Handler.run();
        ok("phase 100: nothing asked", Log.all.stream().noneMatch(x -> x.contains("mode service")));
        LocalServices.s = m;
        m.saver = true;
        m.bed = true;
        R930State.phase(500);
        Handler.run();
        ok("listening, no value yet", m.added == 2 && st().equals("0 0 1 0 0 1"));
        m.init();
        ok("values at the service's init", st().equals("1 1 1 0 0 1"));
        R930State.phase(550);
        R930State.phase(600);
        R930State.phase(1000);
        Handler.run();
        ok("one registration only", m.added == 2);
        m.saver = false;
        m.go();
        ok("saver off", st().equals("1 0 1 0 0 1"));
        m.saver = true;
        m.go();
        ok("saver on", st().equals("1 1 1 0 0 1"));
        m.bed = false;
        m.go();
        ok("bedtime off", st().equals("0 1 1 0 0 1"));
        m.plug = true;
        bat(80, 4);
        m.go();
        ok("on the charger: saver not in force", st().equals("0 0 1 0 4 1"));
        m.bed = true;
        m.go();
        ok("bedtime on the charger", st().equals("1 0 1 0 4 1"));
        m.plug = false;
        bat(80, 0);
        m.go();
        ok("off the charger: saver again", st().equals("1 1 1 0 0 1"));
        int s = SystemProperties.all.size();
        m.was.clear();
        m.go();
        ok("same values again: not published", SystemProperties.all.size() == s);
        c.getContentResolver().set("low_power", 0);
        c.getContentResolver().set("bedtime_mode", 0);
        Handler.run();
        ok("the settings are no source any more",
                SystemProperties.all.size() == s
                        && !c.getContentResolver().o.containsKey("low_power")
                        && !c.getContentResolver().o.containsKey("bedtime_mode"));
        c.getContentResolver().set("wear_wrist_orientation_mode", 3);
        c.getContentResolver().set("ambient_touch_to_wake", 0);
        Handler.run();
        ok("position and touch as before", st().equals("1 1 0 1 0 0"));
        s = SystemProperties.all.size();
        ok("touch bezel: on without a setting, said once", bezel(1).equals("1"));
        c.getContentResolver().set("setting_touch_bezel_on", 0);
        Handler.run();
        ok("touch bezel off", bezel(2).equals("0"));
        c.getContentResolver().set("setting_touch_bezel_on", 1);
        Handler.run();
        ok("touch bezel on again, the rest not published anew",
                bezel(3).equals("1") && SystemProperties.all.size() == s);
        fresh("48160\n");
        m = new Modes();
        m.saver = true;
        R930State.phase(500);
        Handler.run();
        ok("service missing at 500, driver never reached: state all the same",
                st().equals("0 0 1 0 0 1"));
        LocalServices.s = m;
        m.up = true;
        R930State.phase(550);
        Handler.run();
        ok("there at 550, already up: value at once", st().equals("0 1 1 0 0 1") && m.added == 2);
        fresh("48160\n");
        boot(80);
        for (int p : new int[] {500, 550, 600, 1000}) R930State.phase(p);
        Handler.run();
        ok("service never there: no error, 0 0", st().equals("0 0 1 0 0 1") && !err(""));
        fresh("48160\n");
        LocalServices.fail = true;
        boot(80);
        R930State.phase(500);
        Handler.run();
        ok("error when asking is caught", st().equals("0 0 1 0 0 1") && err("battery_saver"));
        LocalServices.fail = false;
        m = new Modes();
        m.up = m.saver = true;
        m.refuse = "bedtime_mode";
        LocalServices.s = m;
        R930State.phase(550);
        Handler.run();
        ok("one mode refused, the other works", st().equals("0 1 1 0 0 1") && err("bedtime_mode"));
        m.refuse = "";
        R930State.phase(600);
        Handler.run();
        ok("only the refused one is asked again", m.added == 2);
    }
    static void age() throws Exception {
        fresh("48160\n");
        boot(80);
        ok("start: driver told 481, file untouched",
                rd(k).equals("481\n") && rd(f).equals("48160\n"));
        ok("owner and mode as Samsung's", FileUtils.last.equals(f + " 660 1000 1007"));
        bat(71, 0);
        ok("9 points: not yet", rd(f).equals("48160\n"));
        bat(70, 0);
        ok("10th point", rd(f).equals("48170\n") && rd(k).equals("481\n"));
        bat(75, 4);
        bat(100, 4);
        ok("rises do not count", rd(f).equals("48170\n"));
        bat(58, 0);
        ok("jump of 42 counts whole", rd(f).equals("48212\n") && rd(k).equals("482\n"));
        bat(60, 4);
        bat(55, 4);
        bat(57, 4);
        bat(52, 4);
        ok("losses on the charger count, rises between them do not take away",
                rd(f).equals("48222\n"));
        bat(52, 4);
        bat(52, 0);
        ok("same level again: nothing", rd(f).equals("48222\n"));
        c.send(new Intent(Intent.ACTION_BATTERY_CHANGED).put("plugged", 0));
        Handler.run();
        bat(52, 0);
        down();
        ok("report without a level: ignored", rd(f).equals("48222\n"));
        bat(45, 0);
        down();
        ok("shutdown: the 7 are saved", rd(f).equals("48229\n"));
        down();
        ok("second shutdown report: nothing twice", rd(f).equals("48229\n"));
        restart();
        boot(40);
        ok("restart: told from the file, first level does not count",
                rd(k).equals("482\n") && rd(f).equals("48229\n"));
        bat(30, 0);
        ok("goes on", rd(f).equals("48239\n"));
        fresh("9995");
        boot(50);
        bat(40, 0);
        ok("one digit more, no line end before", rd(f).equals("10005\n") && rd(k).equals("100\n"));
        fresh("48160\n");
        Files.delete(k);
        boot(50);
        bat(40, 0);
        ok("no such driver file: counted, not made", rd(f).equals("48170\n") && !Files.exists(k));
        fresh("48160\n");
        R930Age.sNode = "/dev/full";
        boot(50);
        bat(40, 0);
        bat(30, 0);
        ok("driver refuses: counted once each", rd(f).equals("48180\n") && err("age: driver"));
        for (String[] x : new String[][] {
                     {null, "missing"}, {"", "empty"}, {"0\n", "0"}, {"-1\n", "negative"}}) {
            fresh(x[0]);
            boot(50);
            ok(x[1] + ": 1, driver 0 (Samsung's)", rd(f).startsWith("1\n") && rd(k).equals("0\n"));
            bat(40, 0);
            ok(x[1] + ": then 11", rd(f).startsWith("11\n"));
        }
        for (String x : new String[] {"abc\n", "48x60\n", "\0\0\0\0\0\0", "\n48160\n"}) {
            fresh(x);
            boot(50);
            bat(40, 0);
            down();
            ok("not a number: untouched, driver not told",
                    rd(f).equals(x) && rd(k).isEmpty() && err("age: start") && err("age: save")
                            && st() != null);
        }
        fresh("48160\n");
        f.toFile().setReadable(false);
        boot(50);
        bat(35, 0);
        f.toFile().setReadable(true);
        ok("unreadable: untouched, driver not told", rd(f).equals("48160\n") && rd(k).isEmpty());
        bat(34, 0);
        ok("readable again: nothing lost", rd(f).equals("48176\n") && rd(k).equals("481\n"));
        fresh("48160\n");
        f.toFile().setWritable(false);
        boot(50);
        bat(38, 0);
        ok("unwritable: untouched, driver still told at start",
                rd(f).equals("48160\n") && rd(k).equals("481\n") && err("age: save"));
        f.toFile().setWritable(true);
        down();
        ok("writable again: the points are still there", rd(f).equals("48172\n"));
        fresh(null);
        R930Age.sFile = d.resolve("no/count").toString();
        boot(50);
        bat(30, 0);
        down();
        ok("no folder: no crash, state published", err("age: start") && st().equals("0 0 1 0 0 1"));
    }
}

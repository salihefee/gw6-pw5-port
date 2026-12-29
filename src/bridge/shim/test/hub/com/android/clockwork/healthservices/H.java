// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import android.hardware.contexthub.*;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
/**
 * Automatic Bedtime: the hub as Android's hub service and Pixel's device service use it. java H
 * <new dir>
 */
public class H {
    static int n, bad;
    static Path d;
    static IContextHub hub;
    static final long APP = 5147455389092024387L;
    static final List<String> got = new ArrayList<>();
    static NanoappInfo[] apps;
    static final byte[] ON = {10, 2, 8, 1}, OFF = {10, 2, 8, 0}, SLEEPTIME = {18, 4, 8, 5, 16, 6},
                        NOTIME = {26, 0};
    static void ok(String s, boolean b) {
        n++;
        if (!b)
            bad++;
        System.out.println((b ? "PASS " : "FAIL ") + s);
        if (!b)
            System.out.println("   got " + got + " log " + Log.all);
    }
    /** The answer the way a protobuf reader sees it: "time state". */
    static String read(byte[] b) {
        int i = 0;
        if (b[i++] != 10 || b[i++] != b.length - 2 || b[i++] != 8)
            return "?";
        long t = 0;
        int s = 0;
        do {
            t |= (b[i] & 127L) << s;
            s += 7;
        } while ((b[i++] & 128) != 0);
        return b[i++] == 16 && i == b.length - 1 ? t + " " + b[i] : "?";
    }
    static void ask(byte[] b, int host, long app) throws Exception {
        ContextHubMessage m = new ContextHubMessage();
        m.nanoappId = app;
        m.hostEndPoint = (char) host;
        m.messageBody = b;
        hub.sendMessageToHub(0, m);
    }
    static void ask(byte[] b) throws Exception {
        ask(b, 7, APP);
    }
    static File f() {
        return d.resolve("hub/state").toFile();
    }
    /** What the recorder does. */
    static void said(String s) throws Exception {
        Files.write(d.resolve("hub/new"), (s + "\n").getBytes());
        Files.move(d.resolve("hub/new"), f().toPath(), StandardCopyOption.REPLACE_EXISTING);
        FileObserver.last.onEvent(128, "state");
        Handler.run();
    }
    static String take() {
        String s = got.toString();
        got.clear();
        return s;
    }
    static void start() throws Exception {
        Field s = R930Hub.class.getDeclaredField("sHub");
        s.setAccessible(true);
        s.set(null, null);
        Handler.q.clear();
        got.clear();
        Log.all.clear();
        FileObserver.last = null;
        ServiceManager.b = null;
        R930Hub.sDir = d.resolve("hub").toFile();
        R930Hub.register();
        hub = (IContextHub) ServiceManager.b;
        if (hub != null)
            hub.registerCallback(0, new IContextHubCallback() {
                public void handleContextHubMessage(ContextHubMessage m, String[] p) {
                    SystemClock.ns++;
                    got.add((int) m.hostEndPoint + ":"
                            + (m.nanoappId == APP && m.messageType == 0 && m.permissions.length == 0
                                                    && p.length == 0
                                            ? read(m.messageBody).split(" ")[1]
                                            : "?"));
                }
                public void handleNanoappInfo(NanoappInfo[] a) {
                    apps = a;
                }
            });
    }
    static void boot() throws Exception {
        SystemProperties.m.clear();
        d = Files.createTempDirectory(Paths.get(base), "h");
        start();
        Handler.run();
        SystemProperties.m.put("debug.r930.booted", "1");
    }
    static String base;
    public static void main(String[] z) throws Exception {
        base = z[0];
        Files.createDirectories(Paths.get(base));
        d = Files.createTempDirectory(Paths.get(base), "h");
        start();
        ok("registered at once, before anything on another thread has run",
                ServiceManager.b != null
                        && ServiceManager.name.equals(
                                "android.hardware.contexthub.IContextHub/default")
                        && !d.resolve("hub").toFile().exists());
        IBinder b = ServiceManager.b;
        R930Hub.register();
        ok("only once", ServiceManager.b == b);
        Handler.run();
        ok("then it watches its folder",
                FileObserver.last.on && d.resolve("hub").toFile().isDirectory());
        List<ContextHubInfo> l = hub.getContextHubs();
        ok("one hub", l.size() == 1 && l.get(0).id == 0 && l.get(0).supportedPermissions != null);
        hub.queryNanoapps(0);
        ok("one program: Bedtime",
                apps.length == 1 && apps[0].nanoappId == APP && apps[0].enabled
                        && apps[0].permissions.length == 0 && apps[0].rpcServices.length == 0);
        int u = 0;
        try {
            hub.getHubs();
        } catch (UnsupportedOperationException e) {
            u++;
        }
        try {
            hub.registerEndpointHub(null, null);
        } catch (UnsupportedOperationException e) {
            u++;
        }
        try {
            hub.getEndpoints();
        } catch (UnsupportedOperationException e) {
            u++;
        }
        ok("newer interface: not supported", u == 3);
        boolean good = true;
        for (long t : new long[] {0, 1, 127, 128, 300, 16384, 86400000000000L, Long.MAX_VALUE})
            good &= read(R930Hub.message(t, 2)).equals(t + " 2");
        ok("time written right, small and large", good);
        if (z.length > 1)
            Files.write(Paths.get(z[1]), R930Hub.message(86400000000123L, 2));
        boot();
        ask(ON);
        ok("switched on, nothing known: nothing said", take().equals("[]"));
        said("1 0");
        ok("asleep: on, to the one who asked", take().equals("[7:2]"));
        ok("file taken away", !f().exists());
        said("1 0");
        ok("again asleep: not repeated", take().equals("[]"));
        said("0 0");
        ok("awake: off", take().equals("[7:1]"));
        said("0 0");
        ok("not repeated", take().equals("[]"));
        said("1 0");
        take();
        said("1 1");
        ok("worn again while asleep: off", take().equals("[7:1]"));
        ask(ON);
        ok("and not on again by itself", take().equals("[]"));
        said("0 0");
        ok("awake after it: nothing new", take().equals("[]"));
        said("1 0");
        ok("next sleep: on", take().equals("[7:2]"));
        said("0 0");
        take();
        said("0 1");
        ok("worn again while off: said all the same, as on the Pixel", take().equals("[7:1]"));
        boot();
        said("1 0");
        ok("nobody has asked, not switched on: nothing", take().equals("[]") && !f().exists());
        ask(ON);
        ok("switched on while asleep: on", take().equals("[7:2]"));
        boot();
        said("0 1");
        ok("worn again before anybody has asked: kept", take().equals("[]"));
        ask(SLEEPTIME);
        ok("given to the first caller, once", take().equals("[7:1]"));
        ask(SLEEPTIME);
        ok("once", take().equals("[]"));
        boot();
        ask(ON);
        said("1 0");
        take();
        ask(OFF);
        said("0 0");
        ok("switched off: silent", take().equals("[]"));
        ask(ON);
        ok("switched on again, awake by now: off", take().equals("[7:1]"));
        boot();
        ask(ON);
        ask(SLEEPTIME);
        ask(NOTIME);
        ask(new byte[0]);
        ask(null);
        ask(new byte[] {10});
        ask(new byte[] {99, 1});
        said("1 0");
        ok("other messages change nothing", take().equals("[7:2]"));
        ask(new byte[] {10, 0});
        said("0 0");
        ok("empty switch means off, as in protobuf", take().equals("[]"));
        boot();
        ask(ON, 9, 5147455389092024389L);
        said("1 0");
        ok("message to another program: ignored", take().equals("[]"));
        ask(ON, 7, APP);
        take();
        ask(ON, 12, APP);
        said("0 0");
        ok("device service started anew: the new one is told", take().equals("[12:1]"));
        boot();
        ask(ON);
        said("1 0");
        take();
        Files.write(f().toPath(), "0 0\n".getBytes());
        start();
        ask(ON);
        Handler.run();
        ok("woke up while the interface restarted: told then",
                take().equals("[7:1]") && !f().exists());
        boot();
        SystemProperties.m.clear();
        Files.write(f().toPath(), "1 0\n".getBytes());
        start();
        ask(ON);
        Handler.run();
        ok("left over from before the watch was started: not used", take().equals("[]"));
        boot();
        ask(ON);
        f().mkdir();
        said0();
        ok("unreadable: no crash", take().equals("[]"));
        FileObserver.last.onEvent(128, "new");
        FileObserver.last.onEvent(128, null);
        ok("other names: ignored", Handler.q.isEmpty());
        boot();
        SystemProperties.m.put("debug.r930.bedtime", "0");
        hub.queryNanoapps(0);
        ok("off switch: hub there, no program",
                apps.length == 0 && hub.getContextHubs().size() == 1);
        ask(ON);
        said("1 0");
        ok("nothing passed on, recorder not kept waiting", take().equals("[]") && !f().exists());
        ServiceManager.refuse = true;
        start();
        ok("name refused: logged, no crash",
                ServiceManager.b == null && Log.all.toString().contains("hub"));
        System.out.println(n - bad + " of " + n + " passed");
        System.exit(bad);
    }
    static void said0() {
        FileObserver.last.onEvent(128, "state");
        Handler.run();
    }
}

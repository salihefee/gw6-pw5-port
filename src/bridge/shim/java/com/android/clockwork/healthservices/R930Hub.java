// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.hardware.contexthub.ContextHubInfo;
import android.hardware.contexthub.ContextHubMessage;
import android.hardware.contexthub.EndpointInfo;
import android.hardware.contexthub.HostEndpointInfo;
import android.hardware.contexthub.HubInfo;
import android.hardware.contexthub.IContextHub;
import android.hardware.contexthub.IContextHubCallback;
import android.hardware.contexthub.IEndpointCallback;
import android.hardware.contexthub.IEndpointCommunication;
import android.hardware.contexthub.MessageDeliveryStatus;
import android.hardware.contexthub.NanSessionStateUpdate;
import android.hardware.contexthub.NanoappBinary;
import android.hardware.contexthub.NanoappInfo;
import android.hardware.contexthub.NanoappRpcService;
import android.os.FileObserver;
import android.os.Handler;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import com.android.internal.os.BackgroundThread;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * R930: automatic Bedtime. On the Pixel a program in the sensor chip notices falling asleep and
 * waking and tells Pixel's device service through Android's context hub. Samsung's chip has no such
 * programs, but its own sleep detection. This object stands in the hub's place with that one
 * program and passes on what Samsung's chip says (r930night.c, bedtime()). It lives in
 * system_server, next to the hub service that calls it: no process, no polling, no timer. What is
 * decided (settings, Bedtime set by hand, the question on waking) stays with Pixel's device
 * service. Written anew to behave like that program (mcu_wisteria_p1_1_main.elf,
 * AutoBedtimeModeAlgorithm and
 * ...AppManager): it reports changes only; "off" also when the watch is worn again after 30 s or
 * more; nothing about sleep while switched off; a report nobody has asked for yet is kept for the
 * first caller; the usual sleep time is received and not used. Its own waiting (asleep 18 of 20
 * minutes, awake 5 to 8) is not repeated: Samsung's detection has waited already.
 */
final class R930Hub extends IContextHub.Stub implements Runnable {
    static final long BEDTIME = 5147455389092024387L;
    static final int HUB = 0, NOBODY = 0xfffe;
    static File sDir = new File("/data/system/r930spo2/hub");
    private static R930Hub sHub;

    private final Handler handler = BackgroundThread.getHandler();
    private FileObserver watch;
    private IContextHubCallback callback;
    private int host = NOBODY;
    private byte[] kept;
    private boolean enabled;
    /**
     * Reported last, and what Samsung's chip said last: 0 not known, 1 off or awake, 2 on or
     * asleep.
     */
    private int reported, sleep;

    /**
     * Off switch: setprop debug.r930.bedtime 0. The hub stays (Android waits for it at the start)
     * but has no program, and nothing is passed on.
     */
    static boolean on() {
        return !"0".equals(SystemProperties.get("debug.r930.bedtime", ""));
    }

    /**
     * Hook: the health service starts. Android starts its hub service a little later in the same
     * thread and waits for this name. So nothing else comes before.
     */
    static synchronized void register() {
        if (sHub != null)
            return;
        try {
            R930Hub h = new R930Hub();
            ServiceManager.addService(IContextHub.DESCRIPTOR + "/default", h);
            sHub = h;
            h.handler.post(h::listen);
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "hub", t);
        }
    }

    private void listen() {
        try {
            sDir.mkdirs();
            watch = new FileObserver(sDir.getPath(), FileObserver.MOVED_TO) {
                @Override
                public void onEvent(int event, String name) {
                    if ("state".equals(name))
                        handler.post(R930Hub.this);
                }
            };
            watch.startWatching();
            // Left there while the interface restarted. Of an earlier start of the watch: the
            // recorder deletes it before it sets this.
            if ("1".equals(SystemProperties.get("debug.r930.booted", "")))
                run();
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "hub", t);
        }
    }

    /**
     * The recorder has written "asleep again". Deleting the file tells it that the watch may
     * sleep.
     */
    @Override
    public void run() {
        File f = new File(sDir, "state");
        try {
            if (!f.exists())
                return;
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim();
            if (on())
                said(s.startsWith("1"), s.endsWith(" 1"));
            else
                Log.i(R930Spo2.TAG, "bedtime: switched off");
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "bedtime", t);
        }
        f.delete();
    }

    private synchronized void said(boolean asleep, boolean again) {
        // Worn again: off, whatever was reported before. The program then starts to watch anew.
        if (again) {
            sleep = 0;
            report(1);
            return;
        }
        sleep = asleep ? 2 : 1;
        look();
    }

    private void look() {
        if (enabled && sleep != 0 && sleep != reported)
            report(sleep);
    }

    private void report(int state) {
        reported = state;
        byte[] b = message(SystemClock.elapsedRealtimeNanos(), state);
        Log.i(R930Spo2.TAG,
                "bedtime " + (state == 2 ? "on" : "off") + (host == NOBODY ? ", kept" : ""));
        if (host == NOBODY)
            kept = b;
        else
            send(b);
    }

    /** Response { recommendation = 1 { time = 1 (uint64, ns), state = 2 (1 off, 2 on) } } */
    static byte[] message(long time, int state) {
        byte[] b = new byte[16];
        int n = 2;
        b[n++] = 8;
        for (; (time & ~127L) != 0; time >>>= 7) b[n++] = (byte) (time & 127 | 128);
        b[n++] = (byte) time;
        b[n++] = 16;
        b[n++] = (byte) state;
        b[0] = 10;
        b[1] = (byte) (n - 2);
        return java.util.Arrays.copyOf(b, n);
    }

    private void send(byte[] body) {
        if (callback == null)
            return;
        ContextHubMessage m = new ContextHubMessage();
        m.nanoappId = BEDTIME;
        m.hostEndPoint = (char) host;
        m.messageBody = body;
        m.permissions = new String[0];
        try {
            callback.handleContextHubMessage(m, new String[0]);
        } catch (RemoteException e) {
            Log.e(R930Spo2.TAG, "hub", e);
        }
    }

    /** Request: 1 { on = 1 (bool) }, 2 the usual sleep time, 3 no usual sleep time. */
    @Override
    public synchronized void sendMessageToHub(int hub, ContextHubMessage m) {
        if (m.nanoappId != BEDTIME || !on())
            return;
        host = m.hostEndPoint;
        byte[] b = m.messageBody;
        if (b != null && b.length >= 2 && b[0] == 10) {
            enabled = b.length >= 4 && b[2] == 8 && b[3] != 0;
            Log.i(R930Spo2.TAG, "automatic Bedtime " + (enabled ? "on" : "off"));
        }
        if (kept != null) {
            byte[] k = kept;
            kept = null;
            send(k);
        }
        look();
    }

    @Override
    public List<ContextHubInfo> getContextHubs() {
        ContextHubInfo i = new ContextHubInfo();
        i.name = "R930";
        i.vendor = "R930";
        i.toolchain = "";
        i.id = HUB;
        i.maxSupportedMessageLengthBytes = 4096;
        i.chreApiMajorVersion = 1;
        i.supportedPermissions = new String[0];
        List<ContextHubInfo> l = new ArrayList<>();
        l.add(i);
        return l;
    }

    @Override
    public synchronized void registerCallback(int hub, IContextHubCallback c) {
        callback = c;
    }

    /** The answer goes out at once; the hub service puts it into its own queue. */
    @Override
    public void queryNanoapps(int hub) throws RemoteException {
        IContextHubCallback c;
        synchronized (this) {
            c = callback;
        }
        if (c == null)
            throw new IllegalArgumentException("no callback");
        NanoappInfo[] a = new NanoappInfo[on() ? 1 : 0];
        for (int k = 0; k < a.length; k++) {
            a[k] = new NanoappInfo();
            a[k].nanoappId = BEDTIME;
            a[k].nanoappVersion = 1;
            a[k].enabled = true;
            a[k].permissions = new String[0];
            a[k].rpcServices = new NanoappRpcService[0];
        }
        c.handleNanoappInfo(a);
    }

    @Override
    public long[] getPreloadedNanoappIds(int hub) {
        return on() ? new long[] {BEDTIME} : new long[0];
    }

    // There is nothing to load programs into, and nothing that wants to know about settings,
    // listeners or files.
    @Override
    public void loadNanoapp(int hub, NanoappBinary b, int id) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void unloadNanoapp(int hub, long app, int id) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void enableNanoapp(int hub, long app, int id) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void disableNanoapp(int hub, long app, int id) {
        throw new UnsupportedOperationException();
    }
    @Override
    public void onSettingChanged(byte setting, boolean on) {}
    @Override
    public void onHostEndpointConnected(HostEndpointInfo i) {}
    @Override
    public void onHostEndpointDisconnected(char id) {}
    @Override
    public void onNanSessionStateChanged(NanSessionStateUpdate u) {}
    @Override
    public void setTestMode(boolean on) {}
    @Override
    public void sendMessageDeliveryStatusToHub(int hub, MessageDeliveryStatus s) {}
    // Android then does without the newer interface: "Generic offload API not supported by HAL".
    @Override
    public List<HubInfo> getHubs() {
        throw new UnsupportedOperationException();
    }
    @Override
    public List<EndpointInfo> getEndpoints() {
        throw new UnsupportedOperationException();
    }
    @Override
    public IEndpointCommunication registerEndpointHub(IEndpointCallback c, HubInfo i) {
        throw new UnsupportedOperationException();
    }
    @Override
    public String getInterfaceHash() {
        return IContextHub.HASH;
    }
    @Override
    public int getInterfaceVersion() {
        return IContextHub.VERSION;
    }
}

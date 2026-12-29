// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;

import android.os.FileObserver;
import android.os.SystemProperties;
import android.util.Log;
import com.android.internal.os.BackgroundThread;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * R930: takes finished nights from the recorder (bridge/auto/r930night.c), turns them into
 * Fitbit's records and sends them. NAME.night becomes NAME.work before anything else happens, then
 * NAME.sent, or NAME.bad if it cannot be used. So a night that makes the system crash is not tried
 * again, and none is sent twice.
 */
public final class R930Auto extends FileObserver implements Runnable {
    static final int MOST = 8 << 20,
                     SHARE = 200; // bytes of a file, heartbeat records in one update
    static final long DAY = 86400000L, WRONG = 120000L;
    static File sDir = new File("/data/system/r930spo2");
    static R930Auto sWatch;

    private R930Auto(String dir) {
        super(dir, MOVED_TO);
    }

    /** Off switch: setprop debug.r930.night 0. The nights then wait in the folder. */
    static boolean on() {
        return R930Spo2.on() && !"0".equals(SystemProperties.get("debug.r930.night", ""));
    }

    /** Fitbit has asked for our numbers. */
    static synchronized void start() {
        if (!on())
            return;
        if (sWatch == null) {
            sDir.mkdirs();
            sWatch = new R930Auto(sDir.getPath());
            FileObserver w = sWatch;
            w.startWatching();
        }
        check();
    }

    /** The first waiting night, or null. */
    static String next() {
        String[] a = sDir.list();
        if (a == null)
            return null;
        Arrays.sort(a);
        for (String n : a)
            if (n.endsWith(".night"))
                return n.substring(0, n.length() - 6);
        return null;
    }

    static void check() {
        R930Auto w = sWatch;
        if (w != null && next() != null)
            BackgroundThread.getHandler().postDelayed(w, 0L);
    }

    @Override
    public void onEvent(int event, String name) {
        try {
            if (name != null && name.endsWith(".night"))
                check();
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "night", t);
        }
    }

    @Override
    public void run() {
        try {
            // Every number stands for itself, as on the Pixel: sleep never waits for the others,
            // except shortly after a start, until Fitbit has asked for all it wants.
            if (!on() || !R930Spo2.wanted(R930Spo2.SLEEP)
                    || (R930Spo2.sWanted & 5) != 5 && !R930Spo2.settled()
                    || R930Spo2.sService == null)
                return; // later: Fitbit's next request looks again
            String n = next();
            if (n != null) {
                take(n);
                if (!n.equals(next()))
                    check();
            } // still there: it could not be renamed, no endless loop
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "night", t);
        }
    }

    static void take(String name) {
        File from = new File(sDir, name + ".night"), work = new File(sDir, name + ".work"),
             end = new File(sDir, name + ".bad");
        if (new File(sDir, name + ".sent").exists() || work.exists() || !from.renameTo(work)) {
            from.renameTo(end);
            Log.e(R930Spo2.TAG, "night " + name + ": here before");
            return;
        }
        try {
            if (work.length() > MOST)
                throw new IllegalArgumentException("too long: " + work.length());
            Night n = new Night(Files.readAllBytes(work.toPath()), System.currentTimeMillis());
            if (!R930Spo2.wanted(R930Spo2.OXYGEN))
                n.oxygen = new byte[0];
            if (!R930Spo2.wanted(R930Spo2.WARM))
                n.warm = new byte[0];
            if (n.sleep.isEmpty() && n.oxygen.length == 0 && n.warm.length == 0)
                Log.i(R930Spo2.TAG, "night " + name + ": nothing to send, " + n);
            else {
                R930Spo2.send(n.types(), n.messages());
                Log.i(R930Spo2.TAG, "night " + name + ": " + n);
                end = new File(sDir, name + ".sent");
            }
        } catch (Throwable t) {
            Log.e(R930Spo2.TAG, "night " + name, t);
        }
        if (!work.renameTo(end))
            Log.e(R930Spo2.TAG, "night " + name + ": cannot be renamed");
    }

    /** One recording as Fitbit's messages; plain Java. */
    static final class Night {
        final List<byte[]> sleep = new ArrayList<byte[]>();
        byte[] oxygen = new byte[0], warm = new byte[0];
        int readings;
        int packets, levels, beats, seconds, minutes, good, average, shifted;
        boolean complete;

        Night(byte[] d, long now) {
            R930Sleep s = new R930Sleep();
            R930Warm skin = new R930Warm(R930Warm.SKIN), room = new R930Warm(R930Warm.AMBIENT);
            long[] time = new long[1024];
            byte[] raw = new byte[4096];
            int n = 0;
            for (int o = 0; o + 12 <= d.length;) {
                int kind = d[o], type = d[o + 1] & 255, len = (int) num(d, o + 2, 2), at = o + 12;
                long wall = num(d, o + 4, 8);
                o = at + len;
                if (o > d.length)
                    break; // cut off
                if (kind != 'D' || wall > now + 600000 || wall < now - 30 * DAY)
                    continue;
                if (type == 31 && len >= R930Sleep.PACKET) {
                    if (s.add(Arrays.copyOfRange(d, at, o), wall))
                        packets++;
                    continue;
                }
                if (type == 50 && len >= 7) {
                    warmth(d, at, len, wall, skin, room);
                    continue;
                }
                if (type != 36 || len < 14 || d[at + 4] != 1)
                    continue;
                int c = Math.min((int) num(d, at + 10, 2), (len - 12) / 6);
                long end = wall / DAY * DAY
                        + num(d, at + 6,
                                4); // the chip gives the time of day (UTC) of the last second
                end += DAY * Math.round((double) (wall - end) / DAY);
                if (Math.abs(wall - end) > WRONG) {
                    end = wall;
                    shifted++;
                } // the chip had lost its clock
                for (int i = 0; i < c; i++) {
                    long t = Math.round((end - (c - 1 - i) * 1000L) / 1000.0);
                    int from = at + 14 + 6 * i;
                    if (from + 4 > o || n > 0 && t <= time[n - 1])
                        continue;
                    if (n == time.length) {
                        time = Arrays.copyOf(time, 2 * n);
                        raw = Arrays.copyOf(raw, 8 * n);
                    }
                    time[n] = t;
                    System.arraycopy(d, from, raw, 4 * n++, 4);
                }
            }
            seconds = n;
            List<byte[]> l = s.levelRecords(), b = s.beatRecords();
            levels = l.size();
            beats = b.size();
            for (int i = 0; i == 0 || i < beats; i += SHARE) {
                byte[] x = join(i == 0
                                ? R930Sleep.message(R930Sleep.LEVEL_PROTO, R930Sleep.LEVEL_REC, l)
                                : new byte[0],
                        R930Sleep.message(R930Sleep.BEAT_PROTO, R930Sleep.BEAT_REC,
                                b.subList(i, Math.min(beats, i + SHARE))));
                if (x.length > 0)
                    sleep.add(x);
            }
            readings = skin.finish().size() == 0 ? 0 : skin.readings;
            if (readings > 0) {
                List<byte[]> r = new ArrayList<byte[]>(room.finish());
                r.addAll(skin.done);
                warm = R930Sleep.message(R930Warm.PROTO, R930Warm.REC, r);
            }
            R930Spo2Calc c = new R930Spo2Calc();
            if (!c.run(time, raw, n) || c.minutes == 0)
                return;
            R930Spo2Night g = new R930Spo2Night(c);
            for (int i = 0; i < g.count; i += 60)
                oxygen = join(oxygen, g.minutes(i, Math.min(g.count, i + 60)));
            oxygen = join(oxygen, g.summary());
            minutes = g.count;
            good = g.good;
            average = g.average;
            complete = g.complete;
        }

        /**
         * Samsung's SkinTempHandler: byte 5 = with debug data, byte 6 = values, one a minute, the
         * last one now; each surroundings, skin, quality.
         */
        static void warmth(byte[] d, int at, int len, long wall, R930Warm skin, R930Warm room) {
            int c = d[at + 6] & 255, size = d[at + 5] == 0 ? 9 : 64;
            for (int i = 0; i < c && 7 + (i + 1) * size <= len; i++) {
                int o = at + 7 + i * size;
                long t = wall - (c - 1 - i) * 60000L;
                float r = Float.intBitsToFloat((int) num(d, o, 4)),
                      k = Float.intBitsToFloat((int) num(d, o + 4, 4));
                if (d[o + 8] != 0 || !(k > 15 && k < 45 && r > -20 && r < 60))
                    continue;
                skin.add(t, k);
                room.add(t, r);
            }
        }

        int[] types() {
            int[] t =
                    new int[sleep.size() + (oxygen.length > 0 ? 1 : 0) + (warm.length > 0 ? 1 : 0)];
            Arrays.fill(t, R930Spo2.SLEEP);
            if (oxygen.length > 0)
                t[sleep.size()] = R930Spo2.OXYGEN;
            if (warm.length > 0)
                t[t.length - 1] = R930Spo2.WARM;
            return t;
        }

        byte[][] messages() {
            List<byte[]> a = new ArrayList<byte[]>(sleep);
            if (oxygen.length > 0)
                a.add(oxygen);
            if (warm.length > 0)
                a.add(warm);
            return a.toArray(new byte[0][]);
        }

        @Override
        public String toString() {
            return packets + " sleep packets, " + levels + " movement and " + beats
                    + " heartbeat records, " + seconds + " s of blood oxygen in " + minutes
                    + " minutes, " + good + " good, average " + average
                    + (complete ? ", complete" : ", not complete") + ", " + readings
                    + " skin temperatures"
                    + (shifted > 0 ? ", clock wrong in " + shifted + " packets" : "");
        }
    }

    static long num(byte[] b, int o, int n) {
        long v = 0;
        for (int i = n; i-- > 0;) v = v << 8 | b[o + i] & 255;
        return v;
    }

    static byte[] join(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}

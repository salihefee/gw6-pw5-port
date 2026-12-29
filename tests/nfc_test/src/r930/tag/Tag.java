// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.tag;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
/** NFC Forum Type 4 tag, read only, one link. Plain Java, so it can be tested on the laptop. */
final class Tag {
    static final byte[] OK = {(byte) 0x90, 0}, NOT_FOUND = {0x6A, (byte) 0x82}, BAD = {0x6D, 0},
                        RANGE = {0x6B, 0};
    static final byte[] AID = {(byte) 0xD2, 0x76, 0, 0, (byte) 0x85, 1, 1};
    static final byte[] CC = {0, 15, 0x20, 0, (byte) 0xF6, 0, (byte) 0xF6, 4, 6, (byte) 0xE1, 4, 1,
            0, 0, (byte) 0xFF};
    final byte[] ndef;
    private byte[] file;
    private boolean app;
    boolean done;
    Tag(String afterHttps) {
        byte[] u = afterHttps.getBytes(StandardCharsets.UTF_8);
        if (u.length > 200)
            throw new IllegalArgumentException();
        ndef = new byte[2 + 5 + u.length];
        ndef[1] = (byte) (5 + u.length);
        ndef[2] = (byte) 0xD1;
        ndef[3] = 1;
        ndef[4] = (byte) (1 + u.length);
        ndef[5] = 'U';
        ndef[6] = 4; // 4 = "https://"
        System.arraycopy(u, 0, ndef, 7, u.length);
    }
    void reset() {
        file = null;
        app = false;
    }
    byte[] answer(byte[] c) {
        if (c == null || c.length < 4 || c[0] != 0)
            return BAD;
        int p1 = c[2] & 255, p2 = c[3] & 255;
        if (c[1] == (byte) 0xA4) {
            int n = c.length > 4 ? c[4] & 255 : 0;
            if (c.length < 5 + n)
                return BAD;
            byte[] d = Arrays.copyOfRange(c, 5, 5 + n);
            if (p1 == 4) {
                file = null;
                app = Arrays.equals(d, AID);
                return app ? OK : NOT_FOUND;
            }
            if (!app || n != 2 || d[0] != (byte) 0xE1)
                return NOT_FOUND;
            file = d[1] == 3 ? CC : d[1] == 4 ? ndef : null;
            return file != null ? OK : NOT_FOUND;
        }
        if (c[1] == (byte) 0xB0) {
            if (file == null)
                return NOT_FOUND;
            int off = p1 << 8 | p2, le = c.length > 4 ? c[4] & 255 : 0;
            if (le == 0)
                le = 256;
            if (off >= file.length)
                return RANGE;
            int end = Math.min(file.length, off + le);
            byte[] r = Arrays.copyOf(Arrays.copyOfRange(file, off, end), end - off + 2);
            r[r.length - 2] = (byte) 0x90;
            if (file == ndef && end == file.length)
                done = true;
            return r;
        }
        return BAD;
    }
}

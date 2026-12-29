// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.tag;
import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import android.util.Log;
public final class Card extends HostApduService {
    static final String LINK = "example.com";
    static volatile Runnable read;
    private final Tag tag = new Tag(LINK);
    @Override
    public byte[] processCommandApdu(byte[] c, Bundle b) {
        byte[] r = tag.answer(c);
        Log.i("r930nfc",
                "asked " + c.length + " bytes, ins "
                        + (c.length > 1 ? Integer.toHexString(c[1] & 255) : "-") + ", answered "
                        + r.length);
        if (tag.done) {
            tag.done = false;
            Runnable x = read;
            if (x != null)
                x.run();
        }
        return r;
    }
    @Override
    public void onDeactivated(int why) {
        tag.reset();
        Log.i("r930nfc", "phone gone, reason " + why);
    }
}

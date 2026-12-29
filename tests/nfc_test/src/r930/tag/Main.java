// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.tag;
import android.app.Activity;
import android.content.ComponentName;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
/** While this is open, the watch is an NFC tag with a link. */
public final class Main extends Activity {
    private TextView t;
    private int n;
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(18);
        t.setTextColor(-1);
        t.setBackgroundColor(0xFF000000);
        setContentView(t);
    }
    @Override
    protected void onResume() {
        super.onResume();
        NfcAdapter a = NfcAdapter.getDefaultAdapter(this);
        boolean ok = a != null && a.isEnabled()
                && CardEmulation.getInstance(a).setPreferredService(
                        this, new ComponentName(this, Card.class));
        t.setText(ok ? "NFC tag ready\n\nHold your phone\nagainst the watch" : "NFC not ready");
        android.util.Log.i("r930nfc", "open, ready " + ok);
        Card.read = () -> runOnUiThread(() -> t.setText("Link was read\n" + ++n + "x"));
    }
    @Override
    protected void onPause() {
        Card.read = null;
        NfcAdapter a = NfcAdapter.getDefaultAdapter(this);
        if (a != null)
            CardEmulation.getInstance(a).unsetPreferredService(this);
        super.onPause();
    }
}

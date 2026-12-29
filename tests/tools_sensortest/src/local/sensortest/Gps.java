// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package local.sensortest;
import android.app.Activity;
import android.location.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.TextView;
import java.util.*;
public class Gps extends Activity implements LocationListener {
    static final String TAG = "SENSORTEST";
    TextView t;
    LocationManager lm;
    long t0;
    String sat = "none yet", fix = "no fix yet", st = "starting";
    int k;
    final GnssStatus.Callback cb = new GnssStatus.Callback() {
        @Override
        public void onStarted() {
            st = "running";
            Log.i(TAG, "GPS engine started");
            show();
        }
        @Override
        public void onStopped() {
            st = "stopped";
            Log.i(TAG, "GPS engine stopped");
            show();
        }
        @Override
        public void onFirstFix(int ms) {
            Log.i(TAG, "GPS first fix after ms=" + ms);
        }
        @Override
        public void onSatelliteStatusChanged(GnssStatus s) {
            int used = 0, seen = 0;
            float best = 0;
            for (int i = 0; i < s.getSatelliteCount(); i++) {
                if (s.getCn0DbHz(i) > 0)
                    seen++;
                if (s.usedInFix(i))
                    used++;
                best = Math.max(best, s.getCn0DbHz(i));
            }
            sat = seen + " heard, " + used + " used\nbest " + Math.round(best) + " dBHz";
            if (k++ % 5 == 0)
                Log.i(TAG,
                        "GPS satellites listed=" + s.getSatelliteCount() + " heard=" + seen
                                + " used=" + used + " best=" + best);
            show();
        }
    };
    final Map<String, Integer> nm = new TreeMap<>();
    int mc;
    final OnNmeaMessageListener nl = (m, ts) -> {
        String k2 = m.length() > 6 ? m.substring(0, 6) : m;
        int c = nm.merge(k2, 1, Integer::sum);
        if (c <= 2 || m.contains("GSV") && c % 10 == 0)
            Log.i(TAG,
                    "NMEA #" + c + " "
                            + (k2.contains("RMC") || k2.contains("GGA") || k2.contains("GLL")
                                                    || k2.contains("GNS")
                                            ? k2 + " (position text left out)"
                                            : m.trim()));
    };
    final GnssMeasurementsEvent.Callback mcb = new GnssMeasurementsEvent.Callback() {
        @Override
        public void onGnssMeasurementsReceived(GnssMeasurementsEvent e) {
            if (mc++ % 5 == 0)
                Log.i(TAG, "MEASUREMENTS event=" + mc + " signals=" + e.getMeasurements().size());
        }
    };
    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(16);
        t.setTextColor(0xffffffff);
        t.setBackgroundColor(0xff000000);
        setContentView(t);
        lm = getSystemService(LocationManager.class);
        t0 = SystemClock.elapsedRealtime();
        show();
    }
    @Override
    protected void onStart() {
        super.onStart();
        try {
            Log.i(TAG,
                    "GPS enabled=" + lm.isProviderEnabled("gps")
                            + " hardware=" + lm.getGnssHardwareModelName());
            lm.registerGnssStatusCallback(cb, new Handler(getMainLooper()));
            Log.i(TAG, "NMEA listener " + lm.addNmeaListener(nl, new Handler(getMainLooper())));
            Log.i(TAG,
                    "MEASUREMENT listener "
                            + lm.registerGnssMeasurementsCallback(
                                    mcb, new Handler(getMainLooper())));
            lm.requestLocationUpdates("gps", 1000, 0f, this, getMainLooper());
        } catch (Exception e) {
            st = e.toString();
            Log.e(TAG, "GPS " + e);
            show();
        }
    }
    @Override
    protected void onStop() {
        lm.removeUpdates(this);
        lm.unregisterGnssStatusCallback(cb);
        lm.removeNmeaListener(nl);
        lm.unregisterGnssMeasurementsCallback(mcb);
        Log.i(TAG, "NMEA totals " + nm + " measurements " + mc);
        super.onStop();
    }
    @Override
    public void onLocationChanged(Location l) {
        long s = (SystemClock.elapsedRealtime() - t0) / 1000;
        if (fix.startsWith("no"))
            Log.i(TAG, "GPS got a position after s=" + s + " accuracy_m=" + l.getAccuracy());
        fix = String.format(Locale.US, "%.5f\n%.5f\n+/- %.0f m", l.getLatitude(), l.getLongitude(),
                l.getAccuracy());
        show();
    }
    @Override
    public void onProviderEnabled(String p) {}
    @Override
    public void onProviderDisabled(String p) {
        st = p + " is off";
        show();
    }
    void show() {
        t.setText("GPS " + st + "\n" + sat + "\n" + fix);
    }
}

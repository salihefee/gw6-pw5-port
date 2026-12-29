// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.hardware;
public class SensorManager {
    public static SensorManager one = new SensorManager();
    public static SensorEventListener on;
    public static int starts;
    public Sensor getDefaultSensor(int t) {
        return new Sensor();
    }
    public boolean registerListener(
            SensorEventListener l, Sensor s, int us, int lat, android.os.Handler h) {
        on = l;
        starts++;
        return true;
    }
    public void unregisterListener(SensorEventListener l) {
        on = null;
    }
}

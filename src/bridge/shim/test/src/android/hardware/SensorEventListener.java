// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.hardware;
public interface SensorEventListener {
    void onSensorChanged(SensorEvent e);
    void onAccuracyChanged(Sensor s, int a);
}

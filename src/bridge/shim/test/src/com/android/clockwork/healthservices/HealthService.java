// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package com.android.clockwork.healthservices;
import com.google.android.clockwork.healthservices.types.*;
import java.util.*;
public class HealthService {
    public android.content.Context mContext = new android.content.Context();
    public int got = -1;
    public List<DataUpdate[]> data = new ArrayList<>();
    public boolean fail;
    public final void onFlushCompleted(int i) {
        got = i;
    }
    public final void onDataUpdate(DataUpdate[] a) {
        a = R930Spo2.fromDriver(a);
        if (a == null)
            return;
        if (fail)
            throw new RuntimeException("x");
        data.add(a);
    }
}

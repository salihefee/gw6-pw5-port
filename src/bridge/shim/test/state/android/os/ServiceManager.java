// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public final class ServiceManager {
    public static IBinder thermal;
    public static IBinder getService(String n) {
        return n.equals("thermalservice") ? thermal : null;
    }
}

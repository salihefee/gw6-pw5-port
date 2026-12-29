// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package android.os;
public interface WearModeManagerInternal {
    <T> void addActiveStateChangeListener(
            String id, java.util.concurrent.Executor e, java.util.function.Consumer<T> c);
}

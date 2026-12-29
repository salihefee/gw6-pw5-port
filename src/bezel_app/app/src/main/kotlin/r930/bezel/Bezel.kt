// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.bezel

import android.content.Context
import android.provider.Settings

/**
 * Samsung's own setting for the touch bezel, with its default. In the system, R930State watches it
 * and r930touch tells the touch chip.
 */
object Bezel {
    const val SETTING = "setting_touch_bezel_on"

    fun isOn(context: Context) = Settings.Global.getInt(context.contentResolver, SETTING, 1) != 0

    /** False if the app may not change settings. */
    fun set(context: Context, on: Boolean) = try {
        Settings.Global.putInt(context.contentResolver, SETTING, if (on) 1 else 0)
    } catch (_: SecurityException) {
        false
    }
}

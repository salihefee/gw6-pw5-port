// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.bezel

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Galaxy Watch 6, 40 mm: 432 x 432, round. Pictures go to build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w216dp-h216dp-round-watch-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BezelTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val button get() = rule.onNode(isToggleable())

    private fun setting() = Settings.Global.getString(rule.activity.contentResolver, Bezel.SETTING)

    private fun picture(name: String) {
        rule.waitForIdle()
        val file = File("build/screens/$name.png")
        file.parentFile!!.mkdirs()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun oneButtonSwitchesTheSetting() {
        // never set: on, as on Samsung's software, and only a tap writes it
        button.assertIsOn()
        assertEquals(null, setting())
        picture("on")
        button.performClick()
        button.assertIsOff()
        assertEquals("0", setting())
        picture("off")
        button.performClick()
        button.assertIsOn()
        assertEquals("1", setting())
    }

    @Test
    fun showsAChangeFromOutside() {
        Settings.Global.putInt(rule.activity.contentResolver, Bezel.SETTING, 0)
        rule.activityRule.scenario.recreate()
        button.assertIsOff()
    }
}

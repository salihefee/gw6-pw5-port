// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

package r930.bezel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.MotionScheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.dynamicColorScheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                // the colours of the watch face
                colorScheme = dynamicColorScheme(this) ?: ColorScheme(),
                motionScheme = MotionScheme.expressive()
            ) {
                AppScaffold { BezelScreen() }
            }
        }
    }
}

@Composable
fun BezelScreen() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var on by remember { mutableStateOf(Bezel.isOn(context)) }
    var refused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        on = Bezel.isOn(context)
        onPauseOrDispose {}
    }
    Column(
        Modifier.fillMaxSize().padding(top = 18.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CookieButton(on) {
            refused = !Bezel.set(context, it)
            on = Bezel.isOn(context)
            haptics.performHapticFeedback(
                when {
                    refused -> HapticFeedbackType.Reject
                    on -> HapticFeedbackType.ToggleOn
                    else -> HapticFeedbackType.ToggleOff
                }
            )
        }
        Text(
            stringResource(if (on) R.string.on else R.string.off),
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            stringResource(
                when {
                    refused -> R.string.no_permission
                    on -> R.string.tap_off
                    else -> R.string.tap_on
                }
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** Round when off, a wavy cookie when on. */
@Composable
private fun CookieButton(on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val progress by animateFloatAsState(if (on) 1f else 0f, motion.slowSpatialSpec())
    val container by animateColorAsState(
        if (on) colors.primary else colors.surfaceContainerHigh,
        motion.slowEffectsSpec()
    )
    val content by animateColorAsState(
        if (on) colors.onPrimary else colors.onSurface,
        motion.slowEffectsSpec()
    )
    Box(
        Modifier
            .size(124.dp)
            .clip(MorphShape(progress))
            .background(container)
            .toggleable(on, role = Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(R.drawable.touch),
            stringResource(R.string.app_name),
            Modifier.size(52.dp),
            tint = content
        )
    }
}

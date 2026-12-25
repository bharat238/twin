package com.example.twin.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.twin.domain.model.ThemeChoice

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}

internal fun applySystemBarAppearance(window: Window, view: View, isDark: Boolean) {
    WindowCompat.getInsetsController(window, view).apply {
        isAppearanceLightStatusBars = !isDark
        isAppearanceLightNavigationBars = !isDark
    }
}

@Immutable
data class TwinColors(
    val bg: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val orbA: Color,
    val orbB: Color,
    val laneA: Color,
    val laneB: Color,
    val bar: Color,
    val isDark: Boolean
)

val LocalTwinColors = staticCompositionLocalOf {
    TwinColors(
        bg = TwinTokens.LightBg,
        card = TwinTokens.LightCard,
        ink = TwinTokens.LightInk,
        muted = TwinTokens.LightMuted,
        orbA = TwinTokens.LightOrbA,
        orbB = TwinTokens.LightOrbB,
        laneA = TwinTokens.LightLaneA,
        laneB = TwinTokens.LightLaneB,
        bar = TwinTokens.LightBar,
        isDark = false
    )
}

@Composable
fun TwinTheme(
    themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeChoice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        val lifecycleOwner = LocalLifecycleOwner.current
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            applySystemBarAppearance(window, view, isDark)
        }
        DisposableEffect(lifecycleOwner, view, isDark) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val window = view.context.findActivity()?.window ?: return@LifecycleEventObserver
                    applySystemBarAppearance(window, view, isDark)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    val twinColors = if (isDark) {
        TwinColors(
            bg = TwinTokens.DarkBg,
            card = TwinTokens.DarkCard,
            ink = TwinTokens.DarkInk,
            muted = TwinTokens.DarkMuted,
            orbA = TwinTokens.DarkOrbA,
            orbB = TwinTokens.DarkOrbB,
            laneA = TwinTokens.DarkLaneA,
            laneB = TwinTokens.DarkLaneB,
            bar = TwinTokens.DarkBar,
            isDark = true
        )
    } else {
        TwinColors(
            bg = TwinTokens.LightBg,
            card = TwinTokens.LightCard,
            ink = TwinTokens.LightInk,
            muted = TwinTokens.LightMuted,
            orbA = TwinTokens.LightOrbA,
            orbB = TwinTokens.LightOrbB,
            laneA = TwinTokens.LightLaneA,
            laneB = TwinTokens.LightLaneB,
            bar = TwinTokens.LightBar,
            isDark = false
        )
    }

    val materialScheme = if (isDark) {
        darkColorScheme(
            primary = twinColors.orbA,
            secondary = twinColors.orbB,
            background = twinColors.bg,
            surface = twinColors.card,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = twinColors.ink,
            onSurface = twinColors.ink,
            onSurfaceVariant = twinColors.muted,
            outline = twinColors.ink
        )
    } else {
        lightColorScheme(
            primary = twinColors.orbA,
            secondary = twinColors.orbB,
            background = twinColors.bg,
            surface = twinColors.card,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = twinColors.ink,
            onSurface = twinColors.ink,
            onSurfaceVariant = twinColors.muted,
            outline = twinColors.ink
        )
    }

    CompositionLocalProvider(LocalTwinColors provides twinColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = TwinTypography,
            content = content
        )
    }
}

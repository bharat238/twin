package com.example.twin.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.twin.domain.model.ThemeChoice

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
            onPrimary = readableOnAccent(twinColors.orbA),
            onSecondary = readableOnAccent(twinColors.orbB),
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
            onPrimary = readableOnAccent(twinColors.orbA),
            onSecondary = readableOnAccent(twinColors.orbB),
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

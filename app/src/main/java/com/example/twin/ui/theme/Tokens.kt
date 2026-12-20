package com.example.twin.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Core visual design tokens matching Twin_Demo.html (Section 16).
 */
object TwinTokens {
    // Light tokens
    val LightBg = Color(0xFFF2F4F7)
    val LightLaneA = Color(0xFFFFE9A6)
    val LightLaneB = Color(0xFFCADBFF)
    val LightInk = Color(0xFF1B1F2A)
    val LightMuted = Color(0xFF4F5666)
    val LightOrbA = Color(0xFFFF5A2E)
    val LightOrbB = Color(0xFF2740FF)
    val LightBar = Color(0xFF1B1F2A)
    val LightCard = Color(0xFFFFFFFF)
    val LightDisabledBg = Color(0xFFE0E5EC)
    val LightDisabledFg = Color(0xFF475061)

    // Dark tokens
    val DarkBg = Color(0xFF0F1218)
    val DarkLaneA = Color(0xFF3B3213)
    val DarkLaneB = Color(0xFF16264A)
    val DarkInk = Color(0xFFF1F3F8)
    val DarkMuted = Color(0xFF9AA2B3)
    val DarkOrbA = Color(0xFFFF7A52)
    val DarkOrbB = Color(0xFF6C85FF)
    val DarkBar = Color(0xFFE9ECF4)
    val DarkCard = Color(0xFF1C212B)
    val DarkDisabledBg = Color(0xFF282E3A)
    val DarkDisabledFg = Color(0xFFB8C0D2)

    // Geometry & spacing (4dp grid)
    val CardRadius = 20.dp
    val ButtonRadius = 14.dp
    val OutlineWidth = 3.dp
    val CardShadowOffset = 6.dp
    val ButtonShadowOffset = 4.dp
    val ButtonPressedShift = 3.dp
    val ScreenPadding = 16.dp
    val MaxContentWidth = 440.dp
}

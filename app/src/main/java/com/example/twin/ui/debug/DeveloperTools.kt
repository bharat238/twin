package com.example.twin.ui.debug

import androidx.compose.runtime.Composable
import com.example.twin.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Abstraction for debug-only developer tools (Backend Status, Self-test,
 * test notification trigger, local-mode banner, and FPS overlay toggle).
 *
 * The release source set provides a no-op implementation with zero debug strings
 * or UI. The debug source set keeps developer tools locked in memory until the
 * owner taps the app version line 7 times in Settings.
 */
interface DeveloperTools {
    val isSupported: Boolean
    val unlocked: StateFlow<Boolean>
    fun unlock()
    fun lock()

    @Composable
    fun CompeteBanner(container: AppContainer)

    @Composable
    fun NotificationTestSection(container: AppContainer)

    @Composable
    fun SettingsDeveloperCard(
        container: AppContainer,
        showDebugOverlay: Boolean,
        onToggleDebugOverlay: () -> Unit
    )
}

/**
 * Empty non-debug implementation used by release builds and tests asserting
 * player-facing behaviour without developer UI.
 */
object NoOpDeveloperTools : DeveloperTools {
    override val isSupported: Boolean = false
    override val unlocked: StateFlow<Boolean> = MutableStateFlow(false)
    override fun unlock() = Unit
    override fun lock() = Unit

    @Composable
    override fun CompeteBanner(container: AppContainer) = Unit

    @Composable
    override fun NotificationTestSection(container: AppContainer) = Unit

    @Composable
    override fun SettingsDeveloperCard(
        container: AppContainer,
        showDebugOverlay: Boolean,
        onToggleDebugOverlay: () -> Unit
    ) = Unit
}

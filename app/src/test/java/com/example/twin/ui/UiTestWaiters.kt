package com.example.twin.ui

import android.os.Looper
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import org.robolectric.Shadows
import java.util.concurrent.TimeUnit

internal fun ComposeTestRule.pumpFrames(steps: Int = 8, stepMs: Long = 16L) {
    repeat(steps) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
        mainClock.advanceTimeBy(stepMs)
        mainClock.advanceTimeByFrame()
    }
}

internal fun ComposeTestRule.awaitCondition(
    message: String,
    timeoutMs: Long = 10_000L,
    stepMs: Long = 32L,
    sleepMs: Long = 10L,
    dumpTreeOnTimeout: Boolean = false,
    condition: () -> Boolean
) {
    val start = System.currentTimeMillis()
    while (System.currentTimeMillis() - start < timeoutMs) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
        mainClock.advanceTimeBy(stepMs)
        mainClock.advanceTimeByFrame()
        if (condition()) {
            return
        }
        if (sleepMs > 0L) Thread.sleep(sleepMs)
    }
    if (condition()) return
    val details = if (dumpTreeOnTimeout) {
        val tree = runCatching { onRoot(useUnmergedTree = true).printToString() }.getOrElse { it.toString() }
        ". Tree:\n$tree"
    } else {
        ""
    }
    throw AssertionError("Timed out after ${timeoutMs}ms: $message$details")
}

internal fun ComposeTestRule.awaitTag(
    tag: String,
    timeoutMs: Long = 15_000L,
    stepMs: Long = 48L,
    settleFrames: Int = 2,
    useUnmergedTree: Boolean = false,
    dumpTreeOnTimeout: Boolean = false
) {
    awaitCondition(
        message = "waiting for tag '$tag'",
        timeoutMs = timeoutMs,
        stepMs = stepMs,
        sleepMs = 15L,
        dumpTreeOnTimeout = dumpTreeOnTimeout
    ) {
        onAllNodesWithTag(tag, useUnmergedTree = useUnmergedTree).fetchSemanticsNodes().isNotEmpty()
    }
    if (settleFrames > 0) {
        pumpFrames(settleFrames, 16L)
    }
}

internal fun ComposeTestRule.awaitTagGone(
    tag: String,
    timeoutMs: Long = 10_000L,
    stepMs: Long = 40L,
    settleFrames: Int = 2,
    useUnmergedTree: Boolean = false
) {
    awaitCondition(
        message = "waiting for tag '$tag' to disappear",
        timeoutMs = timeoutMs,
        stepMs = stepMs,
        sleepMs = 15L
    ) {
        onAllNodesWithTag(tag, useUnmergedTree = useUnmergedTree).fetchSemanticsNodes().isEmpty()
    }
    if (settleFrames > 0) {
        pumpFrames(settleFrames, 16L)
    }
}

internal fun ComposeTestRule.awaitText(
    text: String,
    substring: Boolean = false,
    ignoreCase: Boolean = false,
    timeoutMs: Long = 10_000L,
    stepMs: Long = 32L
) {
    awaitCondition(
        message = "waiting for text '$text'",
        timeoutMs = timeoutMs,
        stepMs = stepMs,
        sleepMs = 10L
    ) {
        onAllNodesWithText(text, substring = substring, ignoreCase = ignoreCase)
            .fetchSemanticsNodes().isNotEmpty()
    }
}

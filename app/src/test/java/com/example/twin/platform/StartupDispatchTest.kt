package com.example.twin.platform

import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.ContinuationInterceptor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartupDispatchTest {

    @Test
    fun appContainer_usesBackgroundDispatchersNotMainImmediate() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val appInterceptor = app.container.appScope.coroutineContext[ContinuationInterceptor]
        val ioInterceptor = app.container.ioScope.coroutineContext[ContinuationInterceptor]

        assertEquals(Dispatchers.Default, appInterceptor)
        assertEquals(Dispatchers.IO, ioInterceptor)
        assertNotEquals(Dispatchers.Main.immediate, appInterceptor)
        assertNotEquals(Dispatchers.Main, appInterceptor)
    }

    @Test
    fun appContainer_scopesExecuteOffCallingThread() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val callerThread = Thread.currentThread()

        val appThread = CompletableDeferred<Thread>()
        app.container.appScope.launch {
            appThread.complete(Thread.currentThread())
        }
        val ioThread = CompletableDeferred<Thread>()
        app.container.ioScope.launch {
            ioThread.complete(Thread.currentThread())
        }

        val resolvedAppThread = withTimeout(5_000L) { appThread.await() }
        val resolvedIoThread = withTimeout(5_000L) { ioThread.await() }

        assertTrue(
            "appScope ran on caller thread ${callerThread.name}",
            resolvedAppThread !== callerThread
        )
        assertTrue(
            "ioScope ran on caller thread ${callerThread.name}",
            resolvedIoThread !== callerThread
        )
    }
}

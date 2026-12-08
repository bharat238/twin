package com.example

import com.example.twin.di.AppContainer

/**
 * Test application configured in robolectric.properties so unit tests run with
 * deterministic fake ad/billing/Play Games adapters without checking Build.FINGERPRINT in prod code.
 */
class TestTwinApplication : TwinApplication() {
    override fun createContainer(): AppContainer = AppContainer(this, useRealSdks = false)
}

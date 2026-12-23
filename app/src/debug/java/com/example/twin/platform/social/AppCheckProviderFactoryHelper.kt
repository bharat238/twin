package com.example.twin.platform.social

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

internal object AppCheckProviderFactoryHelper {
    val statusLabel: String = "Debug provider"

    fun getFactory(): AppCheckProviderFactory = DebugAppCheckProviderFactory.getInstance()
}

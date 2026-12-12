package com.example.twin.platform.social

import android.content.Context
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Reads Play Store install referrer once on first launch to extract social invite parameters
 * (e.g. "twin_friend_TWXXXX", "twin_squad_TWXXXX", or "twin_ch_TWCHXXXX").
 */
object InstallReferrerHelper {
    suspend fun fetchInstallReferrerOnce(context: Context): String? = suspendCancellableCoroutine { cont ->
        val client = runCatching { InstallReferrerClient.newBuilder(context.applicationContext).build() }.getOrNull()
        if (client == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        cont.invokeOnCancellation {
            runCatching { client.endConnection() }
        }
        runCatching {
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(responseCode: Int) {
                    val value = if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                        runCatching { client.installReferrer?.installReferrer }.getOrNull()
                    } else null
                    runCatching { client.endConnection() }
                    if (cont.isActive) cont.resume(value)
                }

                override fun onInstallReferrerServiceDisconnected() {
                    if (cont.isActive) cont.resume(null)
                }
            })
        }.onFailure {
            runCatching { client.endConnection() }
            if (cont.isActive) cont.resume(null)
        }
    }
}

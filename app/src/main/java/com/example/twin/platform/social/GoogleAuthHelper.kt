package com.example.twin.platform.social

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

sealed interface GoogleIdTokenOutcome {
    data class Success(val idToken: String) : GoogleIdTokenOutcome
    data object Cancelled : GoogleIdTokenOutcome
    data class Failure(val message: String, val missingConfig: Boolean = false) : GoogleIdTokenOutcome
}

interface GoogleIdTokenProvider {
    suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome
    suspend fun clearCredentialState(context: Context)
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun mapCredentialException(context: Context, error: GetCredentialException): GoogleIdTokenOutcome {
    Log.w("TwinGoogleAuth", "Credential Manager error type=${error.type} msg=${error.errorMessage}")
    return when (error) {
        is GetCredentialCancellationException -> GoogleIdTokenOutcome.Cancelled
        is NoCredentialException -> GoogleIdTokenOutcome.Failure(
            context.getString(R.string.google_signin_no_account)
        )
        is GetCredentialProviderConfigurationException,
        is GetCredentialUnsupportedException -> GoogleIdTokenOutcome.Failure(
            context.getString(R.string.google_signin_unavailable)
        )
        is GetCredentialInterruptedException -> GoogleIdTokenOutcome.Failure(
            context.getString(R.string.google_signin_interrupted)
        )
        else -> GoogleIdTokenOutcome.Failure(
            context.getString(R.string.google_signin_failed)
        )
    }
}

class CredentialManagerGoogleIdTokenProvider(
    private val webClientIdProvider: (Context) -> String = { context ->
        runCatching {
            context.getString(R.string.default_web_client_id).trim()
        }.getOrDefault("")
    }
) : GoogleIdTokenProvider {

    override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome {
        val webClientId = webClientIdProvider(context).trim()
        if (webClientId.isBlank()) {
            return GoogleIdTokenOutcome.Failure(
                message = context.getString(R.string.google_signin_missing_config),
                missingConfig = true
            )
        }
        val activity = context.findActivity() ?: return GoogleIdTokenOutcome.Failure(
            message = context.getString(R.string.google_signin_failed)
        )

        return try {
            val googleOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()
            val credentialManager = CredentialManager.create(activity)
            val response = credentialManager.getCredential(
                context = activity,
                request = request
            )
            val cred = response.credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(cred.data)
                val token = googleIdTokenCredential.idToken.trim()
                if (token.isBlank()) {
                    GoogleIdTokenOutcome.Failure(context.getString(R.string.google_signin_failed))
                } else {
                    GoogleIdTokenOutcome.Success(token)
                }
            } else {
                GoogleIdTokenOutcome.Failure(context.getString(R.string.google_signin_failed))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GoogleIdTokenParsingException) {
            Log.w("TwinGoogleAuth", "Google ID token parsing failed: ${e.javaClass.simpleName}")
            GoogleIdTokenOutcome.Failure(context.getString(R.string.google_signin_failed))
        } catch (e: GetCredentialException) {
            mapCredentialException(context, e)
        } catch (e: Exception) {
            Log.w("TwinGoogleAuth", "Unexpected Google Sign-In failure: ${e.javaClass.simpleName}")
            GoogleIdTokenOutcome.Failure(context.getString(R.string.google_signin_failed))
        }
    }

    override suspend fun clearCredentialState(context: Context) {
        withContext(NonCancellable) {
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }
}

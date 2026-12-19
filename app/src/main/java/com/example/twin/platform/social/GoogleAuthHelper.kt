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

class CredentialManagerGoogleIdTokenProvider : GoogleIdTokenProvider {

    override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome {
        val webClientId = runCatching {
            context.getString(R.string.default_web_client_id).trim()
        }.getOrDefault("")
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
        } catch (e: GetCredentialCancellationException) {
            Log.w("TwinGoogleAuth", "Google Sign-In cancelled by user")
            GoogleIdTokenOutcome.Cancelled
        } catch (e: GoogleIdTokenParsingException) {
            GoogleIdTokenOutcome.Failure(
                e.message ?: context.getString(R.string.google_signin_failed)
            )
        } catch (e: GetCredentialException) {
            GoogleIdTokenOutcome.Failure(
                e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.google_signin_failed)
            )
        } catch (e: Exception) {
            GoogleIdTokenOutcome.Failure(
                e.message ?: context.getString(R.string.google_signin_failed)
            )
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

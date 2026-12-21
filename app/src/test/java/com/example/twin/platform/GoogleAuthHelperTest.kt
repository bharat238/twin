package com.example.twin.platform

import android.content.Context
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.platform.social.mapCredentialException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GoogleAuthHelperTest {

    @Test
    fun `mapCredentialException maps Credential Manager exceptions to friendly localized outcomes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(
            GoogleIdTokenOutcome.Cancelled,
            mapCredentialException(context, GetCredentialCancellationException("user cancelled"))
        )
        assertEquals(
            context.getString(R.string.google_signin_no_account),
            (mapCredentialException(context, NoCredentialException("no cred")) as GoogleIdTokenOutcome.Failure).message
        )
        assertEquals(
            context.getString(R.string.google_signin_unavailable),
            (mapCredentialException(context, GetCredentialProviderConfigurationException("bad cfg")) as GoogleIdTokenOutcome.Failure).message
        )
        assertEquals(
            context.getString(R.string.google_signin_unavailable),
            (mapCredentialException(context, GetCredentialUnsupportedException("unsupported")) as GoogleIdTokenOutcome.Failure).message
        )
        assertEquals(
            context.getString(R.string.google_signin_interrupted),
            (mapCredentialException(context, GetCredentialInterruptedException("interrupted")) as GoogleIdTokenOutcome.Failure).message
        )
        val unknown = mapCredentialException(context, GetCredentialUnknownException("internal SHA-1 mismatch"))
        assertTrue(unknown is GoogleIdTokenOutcome.Failure)
        assertEquals(
            context.getString(R.string.google_signin_failed),
            (unknown as GoogleIdTokenOutcome.Failure).message
        )
    }
}

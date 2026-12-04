package app.notes.secret.cwp.drive.auth

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import app.notes.secret.cwp.drive.DriveException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

sealed interface DriveConnectionState {
    data object Disconnected : DriveConnectionState
    data class Connected(val email: String?) : DriveConnectionState
    /** Previously connected, but the grant is gone or expired. */
    data class NeedsReauthorization(val email: String?) : DriveConnectionState
}

sealed interface AuthStep {
    data class Done(val accessToken: String, val email: String?) : AuthStep
    /** Launch [intentSender] via an IntentSenderRequest launcher, then call [DriveAuthManager.completeAuthorization]. */
    data class NeedsConsent(val intentSender: IntentSender) : AuthStep
}

/**
 * Drive authorization via Google Identity Services AuthorizationClient.
 *
 * - Access tokens are short-lived; they are never persisted or logged. GMS caches them and we ask again on demand.
 * - Only the account email (display only, not a credential) is stored, in private SharedPreferences.
 * - No client secret exists in the app. The Android OAuth client (package name + SHA-1) is resolved by Play Services.
 */
class DriveAuthManager(context: Context) {
    private val appContext = context.applicationContext
    private val client = Identity.getAuthorizationClient(appContext)
    private val prefs = appContext.getSharedPreferences("drive_connection", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<DriveConnectionState> = _state

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE))).build()

    private fun initialState(): DriveConnectionState =
        if (prefs.getBoolean(KEY_CONNECTED, false)) DriveConnectionState.Connected(prefs.getString(KEY_EMAIL, null))
        else DriveConnectionState.Disconnected

    /** Starts, or silently completes, authorization. Used by "Connect Google Drive". */
    suspend fun authorize(): AuthStep = try {
        val result = client.authorize(request).await()
        val pending = result.pendingIntent
        if (result.hasResolution() && pending != null) {
            AuthStep.NeedsConsent(pending.intentSender)
        } else {
            AuthStep.Done(result.requireToken(), markConnected(result))
        }
    } catch (e: ApiException) {
        throw mapApiException(e)
    }

    /** Pass the ActivityResult from the consent screen. */
    suspend fun completeAuthorization(resultCode: Int, data: Intent?): AuthStep.Done {
        if (resultCode != Activity.RESULT_OK || data == null) {
            throw DriveException.NotAuthorized("Authorization was cancelled.")
        }
        return try {
            val result = client.getAuthorizationResultFromIntent(data)
            AuthStep.Done(result.requireToken(), markConnected(result))
        } catch (e: ApiException) {
            throw mapApiException(e)
        }
    }

    /** Silent token fetch for repositories and workers. Throws [DriveException.AuthExpired] if consent is needed again. */
    suspend fun accessToken(): String {
        if (_state.value is DriveConnectionState.Disconnected) throw DriveException.NotAuthorized()
        return when (val step = authorize()) {
            is AuthStep.Done -> step.accessToken
            is AuthStep.NeedsConsent -> {
                _state.value = DriveConnectionState.NeedsReauthorization(prefs.getString(KEY_EMAIL, null))
                throw DriveException.AuthExpired()
            }
        }
    }

    /**
     * Forgets the local connection. With [revoke], also revokes the app's Drive grant at Google
     * (the consent screen appears again on reconnect). Remote files are NOT deleted.
     */
    suspend fun disconnect(revoke: Boolean = true) {
        val account = prefs.getString(KEY_EMAIL, null)?.let { Account(it, "com.google") }
        if (revoke && account != null) {
            try {
                client.revokeAccess(
                    RevokeAccessRequest.builder().setAccount(account).setScopes(listOf(Scope(DRIVE_FILE_SCOPE))).build()
                ).await()
            } catch (_: Exception) {
                // Best effort: local disconnect must still succeed (e.g. offline).
            }
        }
        prefs.edit().clear().apply()
        _state.value = DriveConnectionState.Disconnected
    }

    private fun markConnected(result: AuthorizationResult): String? {
        val email = result.toGoogleSignInAccount()?.email ?: prefs.getString(KEY_EMAIL, null)
        prefs.edit().putBoolean(KEY_CONNECTED, true).putString(KEY_EMAIL, email).apply()
        _state.value = DriveConnectionState.Connected(email)
        return email
    }

    private fun AuthorizationResult.requireToken(): String =
        accessToken ?: throw DriveException.NotAuthorized("Google did not return an access token.")

    private fun mapApiException(e: ApiException): DriveException = when (e.statusCode) {
        12501, 16 -> DriveException.NotAuthorized("Authorization was cancelled.")
        10 -> DriveException.Api(10, "OAuth client not configured: register this app's package name and SHA-1 as an Android OAuth client in Google Cloud Console.")
        7, 15 -> DriveException.Network(e)
        else -> DriveException.Api(e.statusCode, e.message ?: "Authorization failed")
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val KEY_CONNECTED = "connected"
        private const val KEY_EMAIL = "email"
    }
}

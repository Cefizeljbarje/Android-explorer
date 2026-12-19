package com.androidexplorer.fs

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/**
 * Avtorizacija za Google Drive prek Google Identity Services (AuthorizationClient).
 * Zahteva OAuth odjemalca tipa "Android" v Google Cloud Console (ime paketa + SHA-1).
 */
class DriveAuth(private val context: Context) {
    @Volatile
    var accessToken: String? = null
        private set

    var accountEmail: String?
        get() = prefs.getString("email", null)
        private set(v) { prefs.edit().putString("email", v).apply() }

    var connected: Boolean
        get() = prefs.getBoolean("connected", false)
        set(v) { prefs.edit().putBoolean("connected", v).apply() }

    private val prefs get() = context.getSharedPreferences("drive", Context.MODE_PRIVATE)

    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE_DRIVE)))
        .build()

    sealed interface Result {
        data object Ok : Result
        data class NeedsResolution(val intent: PendingIntent) : Result
    }

    /** Poskusi pridobiti žeton; če je potrebna privolitev uporabnika, vrne PendingIntent. */
    suspend fun authorize(): Result {
        val res = Identity.getAuthorizationClient(context).authorize(request).await()
        if (res.hasResolution()) return Result.NeedsResolution(res.pendingIntent!!)
        handle(res)
        return Result.Ok
    }

    fun handleResultIntent(data: Intent?) {
        val res = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        handle(res)
    }

    private fun handle(res: AuthorizationResult) {
        accessToken = res.accessToken
        @Suppress("DEPRECATION")
        res.toGoogleSignInAccount()?.email?.let { accountEmail = it }
        connected = accessToken != null
    }

    /** Vrne veljaven žeton (osveži tiho, če je mogoče). */
    suspend fun token(forceRefresh: Boolean = false): String {
        if (!forceRefresh) accessToken?.let { return it }
        if (forceRefresh) accessToken?.let { runCatching { com.google.android.gms.auth.GoogleAuthUtil.clearToken(context, it) } }
        accessToken = null
        return when (val r = authorize()) {
            is Result.Ok -> accessToken ?: throw AuthRequiredException("Google Drive ni povezan")
            is Result.NeedsResolution -> throw AuthRequiredException("Za Google Drive je potrebna ponovna prijava")
        }
    }

    fun disconnect() {
        accessToken?.let { runCatching { com.google.android.gms.auth.GoogleAuthUtil.clearToken(context, it) } }
        accessToken = null
        connected = false
        accountEmail = null
    }

    companion object {
        const val SCOPE_DRIVE = "https://www.googleapis.com/auth/drive"
    }
}

package com.everyonesoftware.ping

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class GmailConnection(application: Application) : AndroidViewModel(application) {
    private enum class Phase { IDLE, PICKING, AUTHORIZING, CONSENT, LOADING, REVOKING }

    private val client by lazy { Identity.getAuthorizationClient(application) }
    private val api = GmailApi()
    private val scopes = listOf(Scope(READ_ONLY))
    private var phase by mutableStateOf(Phase.IDLE)
    private var selected by mutableStateOf<Account?>(null)
    val accountName get() = selected?.name
    val busy get() = phase != Phase.IDLE
    var mailbox by mutableStateOf<GmailMailbox?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var retryDisconnect by mutableStateOf(false)
        private set
    var consent by mutableStateOf<PendingIntent?>(null)
        private set

    fun chooseAccount(): Intent? {
        if (busy || selected != null) return null
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(getApplication()) != ConnectionResult.SUCCESS) {
            finish("Gmail requires up-to-date Google Play services on this device.")
            return null
        }
        error = null
        phase = Phase.PICKING
        return AccountManager.newChooseAccountIntent(null, null, arrayOf(GOOGLE), null, null, null, null)
    }

    fun accountResult(code: Int, data: Intent?) {
        if (phase != Phase.PICKING) return
        if (code != Activity.RESULT_OK) return finish(null)
        val name = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        val type = data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)
        if (type != GOOGLE || name.isNullOrBlank()) return finish("No Google account was selected.")
        val account = Account(name, GOOGLE)
        selected = account
        authorize(account)
    }

    fun refresh() {
        val account = selected ?: return
        if (!busy && !retryDisconnect) authorize(account)
    }

    private fun authorize(account: Account) {
        error = null
        phase = Phase.AUTHORIZING
        val request = AuthorizationRequest.builder().setAccount(account).setRequestedScopes(scopes)
            .setOptOutIncludingGrantedScopes(true).build()
        client.authorize(request).addOnCompleteListener { task ->
            if (phase != Phase.AUTHORIZING) return@addOnCompleteListener
            if (!task.isSuccessful) {
                finish("Google couldn't authorize Gmail. Check your connection and that your account is a Ping test user.")
                return@addOnCompleteListener
            }
            val result = task.result
            if (result.hasResolution()) {
                val pending = result.pendingIntent ?: return@addOnCompleteListener finish("Google didn't provide a consent screen.")
                phase = Phase.CONSENT
                consent = pending
            } else load(result)
        }
    }

    fun takeConsent(): PendingIntent? = consent.also { consent = null }

    fun consentResult(code: Int, data: Intent?) {
        if (phase != Phase.CONSENT) return
        if (code != Activity.RESULT_OK || data == null) {
            mailbox = null
            return finish("Gmail permission wasn't granted.")
        }
        val result = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (_: ApiException) {
            mailbox = null
            return finish("Gmail permission wasn't granted.")
        }
        load(result)
    }

    fun launchFailed() {
        if (phase == Phase.PICKING || phase == Phase.CONSENT) finish("Couldn't open Google's account screen.")
    }

    private fun load(result: AuthorizationResult) {
        val account = selected ?: return finish("No Google account was selected.")
        val token = result.accessToken
        if (token.isNullOrBlank() || READ_ONLY !in result.grantedScopes) {
            mailbox = null
            return finish("Google didn't grant read-only Gmail access.")
        }
        phase = Phase.LOADING
        viewModelScope.launch {
            try {
                val snapshot = withTimeoutOrNull(45_000) {
                    withContext(Dispatchers.IO) {
                        val verified = api.account(token)
                        if (!verified.equals(account.name, ignoreCase = true)) throw AccountMismatch()
                        api.load(token, verified)
                    }
                }
                if (snapshot == null) return@launch finish("Gmail took too long to respond. Try again.")
                mailbox = snapshot
                finish(null)
            } catch (_: AccountMismatch) {
                mailbox = null
                finish("Gmail returned a different account. No messages were opened.")
            } catch (_: GmailAccessException) {
                mailbox = null
                client.clearToken(ClearTokenRequest.builder().setToken(token).build()).addOnCompleteListener {
                    if (phase == Phase.LOADING) finish("Gmail no longer accepts this authorization. Try again.")
                }
            } catch (_: IOException) {
                finish("Couldn't load Gmail. Check your connection and try again.")
            }
        }
    }

    fun disconnect() {
        val account = selected ?: return
        if (busy) return
        mailbox = null
        phase = Phase.REVOKING
        error = null
        val request = RevokeAccessRequest.builder().setAccount(account).setScopes(scopes).build()
        client.revokeAccess(request).addOnCompleteListener { task ->
            if (phase != Phase.REVOKING) return@addOnCompleteListener
            retryDisconnect = !task.isSuccessful
            if (task.isSuccessful) {
                selected = null
                finish(null)
            } else {
                finish("Mail cleared from Ping. Google access couldn't be revoked. Retry or remove access in your Google Account.")
            }
        }
    }

    private fun finish(message: String?) {
        consent = null
        error = message
        phase = Phase.IDLE
    }

    private class AccountMismatch : IOException()

    private companion object {
        const val GOOGLE = "com.google"
        const val READ_ONLY = "https://www.googleapis.com/auth/gmail.readonly"
    }
}

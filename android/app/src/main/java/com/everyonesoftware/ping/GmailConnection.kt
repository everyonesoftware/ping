package com.everyonesoftware.ping

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class GmailConnection(
    application: Application,
    private val client: Lazy<AuthorizationClient>,
    private val api: GmailApi,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, lazy { Identity.getAuthorizationClient(application) }, GmailApi())

    private enum class Phase { IDLE, PICKING, AUTHORIZING, CONSENT, LOADING, REVOKING }


    private val scopes = listOf(Scope(READ_ONLY))
    private val accountFile = AtomicFile(File(application.noBackupFilesDir, "gmail-account"))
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
    var message by mutableStateOf<OpenMessage?>(null)
        private set
    private var bodyJob: Job? = null

    init {
        val remembered = readAccountRecord()?.takeUnless { it.isBlank() }
        if (remembered != null) {
            val account = Account(remembered, GOOGLE)
            selected = account
            authorize(account, allowConsent = false)
        }
    }

    private fun readAccountRecord(): String? = try {
        accountFile.readFully().decodeToString()
    } catch (_: IOException) {
        null
    }

    private fun writeAccountRecord(name: String): Boolean {
        if (readAccountRecord() == name) return true
        return try {
            val stream = accountFile.startWrite()
            try {
                stream.write(name.encodeToByteArray())
                accountFile.finishWrite(stream)
            } catch (error: IOException) {
                accountFile.failWrite(stream)
                throw error
            }
            readAccountRecord() == name
        } catch (_: IOException) {
            false
        }
    }

    private fun forgetAccount(): Boolean {
        accountFile.delete()
        // Read through AtomicFile so a recoverable backup also counts as a saved account.
        return try {
            accountFile.readFully().isEmpty() || writeAccountRecord("")
        } catch (_: FileNotFoundException) {
            val base = accountFile.baseFile
            val backup = File(base.path + ".bak")
            (confirmedMissing(base) && confirmedMissing(backup)) || writeAccountRecord("")
        } catch (_: IOException) {
            writeAccountRecord("")
        }
    }

    private fun confirmedMissing(file: File): Boolean = try {
        Os.lstat(file.path)
        false
    } catch (error: ErrnoException) {
        error.errno == OsConstants.ENOENT
    }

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

    /** Loads the full text of a listed message. It is held in memory only while it is open. */
    fun openMessage(key: EventKey) {
        val account = selected ?: return
        if (mailbox?.events?.none { it.key == key } != false) return
        bodyJob?.cancel()
        message = OpenMessage(key, MessageBody.Loading)
        bodyJob = viewModelScope.launch {
            val body = try {
                withTimeoutOrNull(45_000) { fetchBody(account, key) }
                    ?: MessageBody.Failed("Gmail took too long to respond.")
            } catch (_: IOException) {
                MessageBody.Failed("Couldn't load the full message. Check your connection.")
            }
            ensureActive()
            message = OpenMessage(key, body)
        }
    }

    fun closeMessage() {
        bodyJob?.cancel()
        message = null
    }

    private suspend fun fetchBody(account: Account, key: EventKey): MessageBody {
        val reconnect = MessageBody.Failed("Gmail needs approval again. Go back and pull to refresh.")
        val result = suspendCancellableCoroutine<AuthorizationResult?> { continuation ->
            client.value.authorize(request(account)).addOnCompleteListener { task ->
                continuation.resume(if (task.isSuccessful) task.result else null)
            }
        } ?: return MessageBody.Failed("Google couldn't authorize Gmail.")
        val token = result.accessToken
        if (result.hasResolution() || token.isNullOrBlank() || READ_ONLY !in result.grantedScopes) {
            return reconnect
        }
        return try {
            withContext(Dispatchers.IO) {
                if (!api.account(token).equals(key.account, ignoreCase = true)) throw AccountMismatch()
                api.body(token, key.originalId)
            }
        } catch (_: AccountMismatch) {
            MessageBody.Failed("Gmail returned a different account. The message wasn't opened.")
        } catch (_: GmailAccessException) {
            client.value.clearToken(ClearTokenRequest.builder().setToken(token).build())
            MessageBody.Failed("Gmail no longer accepts this authorization.")
        }
    }

    private fun request(account: Account) = AuthorizationRequest.builder().setAccount(account)
        .setRequestedScopes(scopes).setOptOutIncludingGrantedScopes(true).build()

    private fun authorize(account: Account, allowConsent: Boolean = true) {
        error = null
        phase = Phase.AUTHORIZING
        client.value.authorize(request(account)).addOnCompleteListener { task ->
            if (phase != Phase.AUTHORIZING) return@addOnCompleteListener
            if (!task.isSuccessful) {
                finish("Google couldn't authorize Gmail. Check your connection and that your account is a Ping test user.")
                return@addOnCompleteListener
            }
            val result = task.result
            if (result.hasResolution()) {
                if (!allowConsent) return@addOnCompleteListener finish("Reconnect Gmail to load your inbox.")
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
            client.value.getAuthorizationResultFromIntent(data)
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
                val remembered = writeAccountRecord(account.name)
                mailbox = snapshot
                finish(if (remembered) null else "Ping couldn't remember this Gmail account for next time.")
            } catch (_: AccountMismatch) {
                mailbox = null
                finish("Gmail returned a different account. No messages were opened.")
            } catch (_: GmailAccessException) {
                mailbox = null
                client.value.clearToken(ClearTokenRequest.builder().setToken(token).build()).addOnCompleteListener {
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
        closeMessage()
        mailbox = null
        // Forget locally before asking Google so an unsuccessful revoke can't restore mail on launch.
        val forgotten = forgetAccount()
        phase = Phase.REVOKING
        error = if (forgotten) null else "Ping couldn't forget this account. Waiting for Google to revoke access."
        val request = RevokeAccessRequest.builder().setAccount(account).setScopes(scopes).build()
        client.value.revokeAccess(request).addOnCompleteListener { task ->
            if (phase != Phase.REVOKING) return@addOnCompleteListener
            retryDisconnect = !task.isSuccessful || !forgotten
            if (!forgotten) {
                finish(if (task.isSuccessful) "Google access was revoked, but Ping couldn't forget this account. Retry disconnecting."
                    else "Ping couldn't forget this account or revoke Google access. Mail may reload if you reopen Ping; retry disconnecting.")
            } else if (task.isSuccessful) {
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

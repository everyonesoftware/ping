package com.everyonesoftware.ping

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import android.system.Os
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GmailConnectionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val accountFile = File(app.noBackupFilesDir, "gmail-account")
    @get:Rule val compose = createComposeRule()

    @Test fun pullingAnEmptyInboxReloadsMailOnRelease() = rememberedAccount {
        val profile = 200 to """{"emailAddress":"test@example.invalid"}"""
        val transport = GmailApiTest.Fixture(
            profile, 200 to "{}", profile, 200 to """{"messages":[{"id":"m1"}]}""",
            200 to """{"id":"m1","labelIds":["INBOX"],"internalDate":"1700000000123",
                "payload":{"headers":[{"name":"Subject","value":"New mail"}]}}""",
        )
        val result = AuthorizationResult(null, "fixture-private-token", null, listOf(readOnly), null, null)
        val refresh = TaskCompletionSource<AuthorizationResult>()
        var authorizations = 0
        val client = fakeClient { method, _ ->
            check(method == "authorize")
            if (++authorizations == 1) Tasks.forResult(result) else refresh.task
        }
        lateinit var connection: GmailConnection
        onMain { connection = GmailConnection(app, lazyOf(client), transport.api) }
        await { connection.mailbox != null }
        compose.setContent { PingApp(connection, connectGmail = {}, manageAccess = { false }, updates = {}) }
        compose.onNodeWithText("No messages in your Gmail inbox").assertExists()
        val list = compose.onNodeWithTag("gmail-list")
        list.performTouchInput { swipeDown() }
        compose.runOnIdle {
            assertEquals(2, authorizations)
            assertTrue(connection.busy)
        }
        compose.onNodeWithText("No messages in your Gmail inbox").assertExists()
        list.performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(2, authorizations) }
        refresh.setResult(result)
        await { !connection.busy }
        compose.onNodeWithText("New mail").assertExists()
        compose.onNodeWithText("No messages in your Gmail inbox").assertDoesNotExist()
    }

    @Test fun openingAMessageLoadsItsPlainTextAndClosingForgetsIt() = rememberedAccount {
        val profile = 200 to """{"emailAddress":"test@example.invalid"}"""
        val transport = GmailApiTest.Fixture(
            profile, 200 to """{"messages":[{"id":"m1"}]}""",
            200 to """{"id":"m1","labelIds":["INBOX"],"internalDate":"1700000000123",
                "snippet":"Short preview","payload":{"headers":[{"name":"Subject","value":"New mail"}]}}""",
            profile, 200 to """{"id":"m1","payload":{"mimeType":"text/plain",
                "body":{"data":"VGhlIHdob2xlIG1lc3NhZ2U"}}}""",
        )
        val result = AuthorizationResult(null, "fixture-private-token", null, listOf(readOnly), null, null)
        val client = fakeClient { method, _ ->
            check(method == "authorize")
            Tasks.forResult(result)
        }
        lateinit var connection: GmailConnection
        onMain { connection = GmailConnection(app, lazyOf(client), transport.api) }
        await { connection.mailbox != null }
        compose.setContent { PingApp(connection, connectGmail = {}, manageAccess = { false }, updates = {}) }

        compose.onNodeWithText("New mail").performClick()

        await { connection.message?.body is MessageBody.Plain }
        compose.onNodeWithText("The whole message").assertExists()
        compose.onNodeWithContentDescription("Back to inbox").performClick()
        compose.runOnIdle { assertNull(connection.message) }
    }

    @Test fun connectedInboxStartsWithAToolbarSearchWithoutRedundantHeadings() {
        compose.setContent { GmailInbox(GmailMailbox("test@example.invalid", emptyList()), false, null, {}, {}) }
        compose.onNodeWithContentDescription("Search inbox").assertExists()
        compose.onNodeWithTag("gmail-search").assertDoesNotExist()
        compose.onNodeWithText("No messages in your Gmail inbox").assertExists()
        compose.onNodeWithText("Inbox").assertDoesNotExist()
        compose.onNodeWithText("Recent Gmail", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Read-only", substring = true).assertDoesNotExist()
    }

    @Test fun silentAuthorizationLoadsTheVerifiedInboxAndFailedRevokeDoesNotRestoreIt() = rememberedAccount {
        val transport = GmailApiTest.Fixture(
            200 to """{"emailAddress":"test@example.invalid"}""", 200 to "{}",
        )
        val revoke = TaskCompletionSource<Void>()
        var authorizations = 0
        val client = fakeClient { method, argument ->
            when (method) {
                "authorize" -> {
                    authorizations++
                    val request = argument as AuthorizationRequest
                    assertEquals("test@example.invalid", request.account?.name)
                    assertEquals(listOf(readOnly), request.requestedScopes.map { it.scopeUri })
                    Tasks.forResult(AuthorizationResult(null, "fixture-private-token", null, listOf(readOnly), null, null))
                }
                "revokeAccess" -> revoke.task
                else -> error("Unexpected call: $method")
            }
        }
        lateinit var connection: GmailConnection
        onMain { connection = GmailConnection(app, lazyOf(client), transport.api) }
        await { !connection.busy }
        onMain {
            assertEquals("test@example.invalid", connection.mailbox?.account)
            assertEquals(2, transport.requests.size)
            connection.disconnect()
            assertNull(connection.mailbox)
            assertTrue(connection.busy)
            revoke.setException(IOException("fixture rejection"))
        }
        await { !connection.busy }
        onMain {
            assertTrue(connection.retryDisconnect)
            val relaunched = GmailConnection(app, lazyOf(client), transport.api)
            assertNull(relaunched.accountName)
            assertFalse(relaunched.busy)
            assertEquals(1, authorizations)
        }
    }

    @Test fun consentResolutionWaitsForAnExplicitRetry() = rememberedAccount {
        val pending = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val client = fakeClient { method, _ ->
            check(method == "authorize")
            Tasks.forResult(AuthorizationResult(null, null, null, emptyList(), null, pending))
        }
        lateinit var connection: GmailConnection
        onMain { connection = GmailConnection(app, lazyOf(client), GmailApiTest.Fixture().api) }
        await { !connection.busy }
        onMain {
            assertNull(connection.takeConsent())
            assertEquals("Reconnect Gmail to load your inbox.", connection.error)
            connection.refresh()
        }
        await { connection.consent != null }
        onMain { assertSame(pending, connection.takeConsent()) }
    }

    @Test fun failedLocalCleanupAndRevocationWarnThatTheAccountMayRestore() = failedDisconnect(directoryMode = 320)

    @Test fun deniedDirectoryLookupDoesNotCountAsSuccessfulCleanup() = failedDisconnect(directoryMode = 256)

    private fun failedDisconnect(directoryMode: Int) = rememberedAccount {
        var authorizations = 0
        val client = fakeClient { method, _ ->
            check(method in setOf("authorize", "revokeAccess"))
            if (method == "authorize") authorizations++
            Tasks.forException<Any>(IOException("fixture rejection"))
        }
        lateinit var connection: GmailConnection
        onMain { connection = GmailConnection(app, lazyOf(client), GmailApiTest.Fixture().api) }
        await { !connection.busy }
        val backup = File(accountFile.path + ".bak")
        assertTrue(accountFile.renameTo(backup))
        val directory = accountFile.parentFile!!.path
        val originalMode = Os.stat(directory).st_mode and 511
        try {
            Os.chmod(directory, directoryMode)
            try {
                onMain { connection.disconnect() }
                await { !connection.busy }
                onMain {
                    assertTrue(connection.retryDisconnect)
                    assertEquals("Ping couldn't forget this account or revoke Google access. Mail may reload if you reopen Ping; retry disconnecting.", connection.error)
                    assertNull(connection.mailbox)
                }
            } finally {
                Os.chmod(directory, originalMode)
            }
            onMain {
                val relaunched = GmailConnection(app, lazyOf(client), GmailApiTest.Fixture().api)
                assertEquals("test@example.invalid", relaunched.accountName)
                assertEquals(2, authorizations)
            }
        } finally {
            backup.delete()
        }
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(test: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        do {
            var satisfied = false
            onMain { satisfied = test() }
            if (satisfied) return
            SystemClock.sleep(20)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Gmail did not reach the expected state")
    }

    private fun rememberedAccount(test: () -> Unit) {
        accountFile.writeText("test@example.invalid")
        try {
            test()
        } finally {
            accountFile.delete()
        }
    }

    private fun fakeClient(invoke: (String, Any?) -> Any?): AuthorizationClient =
        Proxy.newProxyInstance(AuthorizationClient::class.java.classLoader, arrayOf(AuthorizationClient::class.java)) {
            _, method, arguments -> invoke(method.name, arguments?.firstOrNull())
        } as AuthorizationClient

    private val readOnly = "https://www.googleapis.com/auth/gmail.readonly"
}

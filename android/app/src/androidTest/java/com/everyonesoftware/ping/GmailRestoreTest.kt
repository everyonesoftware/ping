package com.everyonesoftware.ping

import android.content.Context
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GmailRestoreTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun freshLaunchUsesTheRememberedAccountWithoutOpeningThePicker() {
        withRememberedAccount {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithText("Connect Gmail in Settings to see your recent email.").assertDoesNotExist()
                compose.onNodeWithText("test@example.invalid").assertExists()
            }
        }
    }

    @Test fun disconnectForgetsTheAccountBeforeGoogleRevocationCompletes() {
        withRememberedAccount { accountFile ->
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription("Settings").performClick()
                val disconnect = hasText("Disconnect Gmail") and isEnabled()
                compose.waitUntil(30_000) { compose.onAllNodes(disconnect).fetchSemanticsNodes().size == 1 }
                compose.onNode(disconnect).performClick()
                compose.runOnIdle { assertFalse(accountFile.exists()) }
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithText("Connect Gmail in Settings to see your recent email.").assertExists()
            }
        }
    }

    private fun withRememberedAccount(test: (File) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val accountFile = File(context.noBackupFilesDir, "gmail-account")
        accountFile.writeText("test@example.invalid")
        try {
            test(accountFile)
        } finally {
            accountFile.delete()
        }
    }
}

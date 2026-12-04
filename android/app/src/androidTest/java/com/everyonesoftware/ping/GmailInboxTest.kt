package com.everyonesoftware.ping

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GmailInboxTest {
    @get:Rule val compose = createComposeRule()

    @Test fun emailsFromTheSameSenderOpenIndividuallyAndBackKeepsSearch() {
        val emails = listOf(
            event("camera", "Camera listing", "Your camera is live.", 1700000001000L),
            event("keyboard", "Keyboard listing", "Your keyboard is live.", 1700000000000L),
        )
        compose.setContent { GmailInbox(GmailMailbox("demo@example.test", emails), {}) }
        compose.onAllNodesWithText("seller@example.test").assertCountEquals(2)
        compose.onNodeWithTag("gmail-search").performTextInput("keyboard")
        compose.onNodeWithText("Camera listing").assertDoesNotExist()
        compose.onNodeWithText("Keyboard listing").performClick()
        compose.onNodeWithText("Message details").performClick()
        compose.onNodeWithText("demo@example.test").assertExists()
        compose.onNodeWithText("Your keyboard is live.").assertExists()
        compose.onNodeWithContentDescription("Back to inbox").performClick()
        compose.onNodeWithText("Keyboard listing").assertExists()
        compose.onNodeWithText("Camera listing").assertDoesNotExist()
    }

    private fun event(id: String, subject: String, snippet: String, time: Long) =
        Event(EventKey(Source.EMAIL, "demo@example.test", id), "seller@example.test", time, snippet, subject = subject)
}

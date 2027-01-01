package com.everyonesoftware.ping

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GmailInboxTest {
    @get:Rule val compose = createComposeRule()

    @Test fun searchExpandsFromTheToolbarAndPushesTheListDown() {
        val emails = listOf(event("camera", "Camera listing", "Preview", 1700000000000L))
        compose.setContent { GmailInbox(GmailMailbox("demo@example.test", emails), false, null, {}, {}) }
        val list = compose.onNodeWithTag("gmail-list")
        val top = list.getUnclippedBoundsInRoot().top
        val search = compose.onNodeWithContentDescription("Search inbox")
        val origin = search.getUnclippedBoundsInRoot()
        assertTrue(origin.right <= compose.onNodeWithContentDescription("Settings").getUnclippedBoundsInRoot().left)
        val input = compose.onNodeWithTag("gmail-search")
        input.assertDoesNotExist()
        val motion = compose.onNodeWithTag("gmail-search-motion")

        compose.mainClock.autoAdvance = false
        try {
            search.performTouchInput { click() }
            compose.mainClock.advanceTimeBy(80)
            val opening = motion.getUnclippedBoundsInRoot()
            val movingTop = list.getUnclippedBoundsInRoot().top
            compose.mainClock.advanceTimeBy(400)
            val expanded = motion.getUnclippedBoundsInRoot()
            val expandedTop = list.getUnclippedBoundsInRoot().top
            assertTrue(opening.left < origin.left && opening.left > expanded.left)
            assertTrue(movingTop > top && movingTop < expandedTop)
            assertTrue(expanded.bottom <= expandedTop)
            input.assertIsFocused()

            compose.onNodeWithContentDescription("Dismiss search").performClick()
            compose.mainClock.advanceTimeBy(80)
            val closing = motion.getUnclippedBoundsInRoot()
            assertTrue(closing.left > expanded.left && closing.left < origin.right)
            val returningTop = list.getUnclippedBoundsInRoot().top
            assertTrue(returningTop < expandedTop && returningTop > top)
            compose.mainClock.advanceTimeBy(400)
            assertEquals(top, list.getUnclippedBoundsInRoot().top)
            input.assertDoesNotExist()
            search.assertIsDisplayed()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun newestDateAndRefreshErrorsAreVisibleAtTheTop() {
        val original = List(15) { event("old$it", "Original $it", "Preview", 1700000000000L) }
        val mailbox = mutableStateOf(GmailMailbox("demo@example.test", original))
        val error = mutableStateOf<String?>(null)
        compose.setContent { GmailInbox(mailbox.value, false, error.value, {}, {}) }
        compose.onNodeWithText("Original 0").assertIsDisplayed()
        compose.runOnIdle { error.value = "Couldn't load Gmail. Try again." }
        compose.onNodeWithText("Couldn't load Gmail. Try again.").assertIsDisplayed()
        compose.runOnIdle {
            error.value = null
            mailbox.value = GmailMailbox("demo@example.test", listOf(event("new", "Newest mail", "Preview", 1700172800000L)) + original)
        }
        compose.onNodeWithText("Newest mail").assertIsDisplayed()
    }

    @Test fun emailsFromTheSameSenderOpenIndividuallyAndBackKeepsSearch() {
        val emails = listOf(
            event("camera", "Camera listing", "Your camera is live.", 1700000001000L),
            event("keyboard", "Keyboard listing", "Your keyboard is live.", 1700000000000L),
        )
        compose.setContent { GmailInbox(GmailMailbox("demo@example.test", emails), false, null, {}, {}) }
        compose.onAllNodesWithText("seller@example.test").assertCountEquals(2)
        compose.onNodeWithContentDescription("Search inbox").performClick()
        compose.onNodeWithTag("gmail-search").performTextInput("keyboard")
        compose.onNodeWithText("Camera listing").assertDoesNotExist()
        compose.onNodeWithText("Keyboard listing").performClick()
        compose.onNodeWithText("Message details").performClick()
        compose.onNodeWithText("demo@example.test").assertExists()
        compose.onNodeWithText("Your keyboard is live.").assertExists()
        compose.onNodeWithContentDescription("Back to inbox").performClick()
        compose.onNodeWithText("Keyboard listing").assertExists()
        compose.onNodeWithText("Camera listing").assertDoesNotExist()
        compose.onNodeWithContentDescription("Dismiss search").performClick()
        compose.onNodeWithText("Camera listing").assertIsDisplayed()
    }

    @Test fun aFailedBodyKeepsThePreviewAndCanBeRetried() {
        val email = event("camera", "Camera listing", "Your camera is live.", 1700000000000L)
        val opened = mutableListOf<EventKey>()
        val message = OpenMessage(email.key, MessageBody.Failed("Couldn't load the full message."))
        compose.setContent {
            GmailInbox(GmailMailbox("demo@example.test", listOf(email)), false, null, {}, {},
                message = message, openMessage = { opened.add(it) })
        }
        compose.onNodeWithText("Camera listing").performClick()
        compose.onNodeWithText("Your camera is live.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(listOf(email.key, email.key), opened) }
    }

    private fun event(id: String, subject: String, snippet: String, time: Long) =
        Event(EventKey(Source.EMAIL, "demo@example.test", id), "seller@example.test", time, snippet, subject = subject)
}

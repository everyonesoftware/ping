package com.everyonesoftware.ping

import android.os.Build
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InboxTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun manualScreenshotsAreAllowedWhenRecentsCanBeProtectedSeparately() {
        compose.activityRule.scenario.onActivity { activity ->
            val expected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) 0 else FLAG_SECURE
            assertEquals(expected, activity.window.attributes.flags and FLAG_SECURE)
        }
    }

    @Test fun gmailSettingsDoesNotOpenTheSampleInbox() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Connect Gmail").assertExists()
        compose.onNodeWithText("Explore sample inbox").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back from settings").performClick()
        compose.onNodeWithText("Explore sample inbox").assertExists()
    }

    @Test fun emptyStartupAndPersonFirstTimeline() {
        compose.onAllNodesWithText("Camilla").assertCountEquals(0)
        compose.onNodeWithText("Explore sample inbox").performClick()
        compose.onAllNodesWithText("Email")[0].performClick()
        compose.onAllNodesWithText("Camilla").assertCountEquals(1)
        compose.onNodeWithText("Camilla").performClick()
        compose.onNodeWithText("Friday dinner").assertExists()
        compose.onNodeWithText("Missed call").assertExists()
        compose.onNodeWithText("See you at 7?").assertExists()
        compose.onNodeWithContentDescription("Back to inbox").performClick()
        compose.onNodeWithTag("search").performTextInput("sketches")
        compose.onAllNodesWithText("Camilla").assertCountEquals(0)
        compose.onNodeWithText("Alex Rivera").assertExists()
    }

    @Test fun callBackStaysSimulated() {
        compose.onNodeWithText("Explore sample inbox").performClick()
        compose.onNodeWithTag("calls-tab").performClick()
        compose.onNodeWithText("Camilla").performClick()
        compose.onNodeWithText("Call back").performClick()
        compose.onNodeWithText("No call will be placed.").assertExists()
    }

    @Test fun inboxSearchDoesNotHideTheCallLog() {
        compose.onNodeWithText("Explore sample inbox").performClick()
        compose.onNodeWithTag("search").performTextInput("sketches")
        compose.onNodeWithTag("calls-tab").performClick()
        compose.onNodeWithText("Missed call").assertExists()
        compose.onNodeWithText("Maya Chen").assertExists()
    }

    @Test fun toolbarBackFromCallsReturnsToSampleInbox() {
        compose.onNodeWithText("Explore sample inbox").performClick()
        compose.onNodeWithTag("calls-tab").performClick()
        compose.onNodeWithContentDescription("Back to inbox").performClick()
        compose.onNodeWithText("One conversation per person").assertExists()
    }
}

package com.everyonesoftware.ping

import android.os.Build
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

    @Test fun signedOutHomeOffersGmailSettingsWithoutASampleInbox() {
        compose.onNodeWithText("All your messages and calls, in one place.").assertExists()
        compose.onNodeWithText("Explore sample inbox").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Connect Gmail").assertExists()
        compose.onNodeWithContentDescription("Back from settings").performClick()
        compose.onNodeWithText("All your messages and calls, in one place.").assertExists()
        compose.onNodeWithText("Explore sample inbox").assertDoesNotExist()
    }
}

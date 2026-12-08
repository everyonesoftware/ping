package com.everyonesoftware.ping

import android.os.Build
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InboxTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun searchResultsStayScrollableAboveTheRealKeyboard() {
        val events = List(12) { index ->
            Event(EventKey(Source.EMAIL, "demo@example.test", "message-$index"), "seller@example.test",
                1700000120000L - index * 1000, "Preview", subject = "Listing $index")
        }
        val decor = compose.activity.window.decorView
        fun imeVisible() = compose.runOnIdle {
            ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        compose.activityRule.scenario.onActivity { activity ->
            assertEquals(SOFT_INPUT_ADJUST_RESIZE, activity.window.attributes.softInputMode and SOFT_INPUT_MASK_ADJUST)
            activity.setContent { GmailInbox(GmailMailbox("demo@example.test", events), false, null, {}, {}) }
        }
        val list = compose.onNodeWithTag("gmail-list")
        val initialBottom = list.getUnclippedBoundsInRoot().bottom
        compose.waitUntil(timeoutMillis = 5_000) { compose.runOnIdle { decor.hasWindowFocus() } }
        compose.onNodeWithContentDescription("Search inbox").performTouchInput { click() }
        val field = compose.onNodeWithTag("gmail-search")
        field.assertIsFocused()
        compose.waitUntil(timeoutMillis = 5_000) { imeVisible() }
        assertTrue(list.getUnclippedBoundsInRoot().bottom < initialBottom)
        field.performTextInput("Listing")
        list.performScrollToIndex(12)
        compose.onNodeWithText("Listing 11").assertIsDisplayed()
        field.performImeAction()
        compose.waitUntil(timeoutMillis = 5_000) { !imeVisible() }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        field.assertDoesNotExist()
        compose.onNodeWithContentDescription("Search inbox").assertIsDisplayed()
    }

    @Test fun signedOutSettingsShowTheInstalledDebugVersionWithoutProductionUpdateActions() {
        val activity = compose.activity
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Connect Gmail").assertExists()
        compose.onNodeWithText("Current Version: $version").performScrollTo().assertExists()
        compose.onNodeWithTag("updates-check").assertDoesNotExist()
        compose.onNodeWithText("Install update").assertDoesNotExist()
        val permissions = activity.packageManager.getPackageInfo(
            activity.packageName, android.content.pm.PackageManager.GET_PERMISSIONS,
        ).requestedPermissions.orEmpty()
        org.junit.Assert.assertFalse(android.Manifest.permission.REQUEST_INSTALL_PACKAGES in permissions)
    }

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

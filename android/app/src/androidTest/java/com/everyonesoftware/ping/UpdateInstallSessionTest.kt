package com.everyonesoftware.ping

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateInstallSessionTest {
    @Test fun pauseAndResumeWhileValidatingDoesNotOpenPermissionSettings() {
        verifyInterruptedTap(Destination.PERMISSION_SETTINGS)
    }

    @Test fun pauseAndResumeWhileValidatingDoesNotOpenInstaller() {
        verifyInterruptedTap(Destination.INSTALLER)
    }

    @Test fun leavingThePanelWhileValidatingDoesNotAuthorizeTheReopenedPanel() {
        verifyInterruptedTap(Destination.INSTALLER, leavePanel = true)
    }

    private fun verifyInterruptedTap(destination: Destination, leavePanel: Boolean = false) {
        runBlocking(Dispatchers.Main) {
            withTimeout(5_000) {
                val owner = object : LifecycleOwner {
                    override val lifecycle = LifecycleRegistry(this)
                }
                val lifecycle = owner.lifecycle
                lifecycle.currentState = Lifecycle.State.RESUMED
                val session = UpdateInstallSession(lifecycle).also(lifecycle::addObserver)
                val validationResult = CompletableDeferred<Destination>()
                val launched = mutableListOf<Destination>()
                val handoff = session.onTap<Destination> { launched.add(it) }
                val pending = async(start = CoroutineStart.UNDISPATCHED) { handoff(validationResult.await()) }

                assertFalse(pending.isCompleted)
                val currentSession = if (leavePanel) {
                    session.close()
                    UpdateInstallSession(lifecycle).also(lifecycle::addObserver)
                } else {
                    lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                    lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                    session
                }
                assertEquals(Lifecycle.State.RESUMED, lifecycle.currentState)
                validationResult.complete(destination)
                assertFalse("An interrupted tap must not open $destination", pending.await())
                assertTrue(launched.isEmpty())

                assertTrue(currentSession.onTap<Destination> { launched.add(it) }(destination))
                assertEquals(listOf(destination), launched)
                currentSession.close()
            }
        }
    }

    private enum class Destination { PERMISSION_SETTINGS, INSTALLER }
}

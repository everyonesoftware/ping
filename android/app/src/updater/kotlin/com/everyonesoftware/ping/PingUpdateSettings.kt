package com.everyonesoftware.ping

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import net.everyonesoftware.android.updates.GitHubApkClient
import net.everyonesoftware.android.updates.GitHubApkOffer
import net.everyonesoftware.android.updates.UpdateApkExpectation
import net.everyonesoftware.android.updates.UpdateApkHandoff
import net.everyonesoftware.android.updates.UpdateApkInstaller
import net.everyonesoftware.android.updates.UpdateApkVerificationException
import net.everyonesoftware.android.updates.UpdateApkVerifier
import net.everyonesoftware.android.updates.UpdatePanelContent
import net.everyonesoftware.android.updates.UpdatePanelOffer
import net.everyonesoftware.android.updates.UpdatePanelStage
import net.everyonesoftware.android.updates.UpdatePanelState

@Composable
internal fun rememberPingUpdateSettings(activity: ComponentActivity): @Composable () -> Unit {
    val installed = remember(activity) { installedPingVersion(activity) }
    if (activity.packageName != "com.everyonesoftware.ping" ||
        activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    ) return { InstalledVersion(installed.name) }

    val updates = remember(activity) { activity.viewModels<PingUpdates>() }.value
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updates.permissionReturned()
    }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updates.installerReturned(it.resultCode)
    }
    LaunchedEffect(updates) { updates.startupCheck() }
    return {
        val installSession = remember(activity) { UpdateInstallSession(activity.lifecycle) }
        DisposableEffect(installSession) {
            activity.lifecycle.addObserver(installSession)
            onDispose { installSession.close() }
        }
        UpdatePanelContent(updates.panel, updates::check, updates::download, updates::cancelDownload) {
            if (!updates.canInstall) Text("Allow installs for Ping in Android Settings, then return and tap Install update.")
            Button(enabled = !updates.handoffBusy, onClick = {
                updates.install(installSession.onTap { handoff ->
                    when (handoff) {
                        is UpdateApkHandoff.NeedsPermission -> permission.launch(handoff.intent)
                        is UpdateApkHandoff.Ready -> installer.launch(handoff.intent)
                    }
                })
            }) { Text(if (updates.canInstall) "Install update" else "Allow installs for Ping") }
        }
    }
}

internal class PingUpdates(app: Application) : AndroidViewModel(app) {
    private val installed = installedPingVersion(app)
    private val client = GitHubApkClient("everyonesoftware", "ping", "ping-android")
    private val installer = UpdateApkInstaller(app)
    private val verifier = UpdateApkVerifier(app)
    private var startupStarted = false
    private var task: Job? = null
    private var offer: GitHubApkOffer? = null
    private var staged: File? = null
    private var waitingForResult = false
    var canInstall by mutableStateOf(installer.canRequestInstall())
        private set
    var handoffBusy by mutableStateOf(false)
        private set
    var panel by mutableStateOf(UpdatePanelState(installed.name, UpdatePanelStage.IDLE, false, null, null, 0L))
        private set

    fun startupCheck() {
        if (startupStarted) return
        startupStarted = true
        check()
    }

    fun check() {
        if (busy()) return
        val previous = staged
        staged = null
        offer = null
        panel = panel.copy(stage = UpdatePanelStage.CHECKING, release = null, error = null, downloadedBytes = 0L)
        task = viewModelScope.launch {
            try {
                val found = runInterruptible(Dispatchers.IO) {
                    previous?.delete()
                    val staleBefore = System.currentTimeMillis() - STAGING_TTL_MS
                    installer.stagingDirectory.listFiles()?.filter {
                        (it.name.startsWith("ping-update-") || it.name.startsWith(".apk-update-")) &&
                            it.lastModified() < staleBefore
                    }?.forEach { it.delete() }
                    val current = installedPingVersion(getApplication())
                    current to client.check(current.build)
                }
                val (current, update) = found
                offer = update
                panel = panel.copy(installedVersion = current.name,
                    stage = if (update == null) UpdatePanelStage.IDLE else UpdatePanelStage.AVAILABLE,
                    hasChecked = true, release = update?.let { UpdatePanelOffer(it.tag, "Ping ${it.version}", it.size, it.changelog) })
            } catch (_: IOException) {
                panel = panel.copy(stage = UpdatePanelStage.ERROR, error = "Couldn't check for updates. Try Check now again.")
            }
        }
    }

    fun download() {
        val selected = offer ?: return
        if (busy() || staged != null) return
        panel = panel.copy(stage = UpdatePanelStage.DOWNLOADING, error = null, downloadedBytes = 0L)
        task = viewModelScope.launch {
            var file: File? = null
            try {
                runInterruptible(Dispatchers.IO) {
                    val directory = installer.stagingDirectory
                    if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Can't create update cache")
                    val target = File.createTempFile("ping-update-", ".apk", directory)
                    file = target
                    var lastProgress = -1L
                    client.download(selected, target) { bytes ->
                        val percent = bytes * 100 / selected.size
                        if (percent != lastProgress) {
                            lastProgress = percent
                            viewModelScope.launch {
                                if (panel.stage == UpdatePanelStage.DOWNLOADING) panel = panel.copy(downloadedBytes = bytes)
                            }
                        }
                    }
                }
                val downloaded = checkNotNull(file)
                panel = panel.copy(stage = UpdatePanelStage.VERIFYING)
                runInterruptible(Dispatchers.IO) { verifier.verify(downloaded, UpdateApkExpectation(selected)) }
                staged = downloaded
                canInstall = installer.canRequestInstall()
                panel = panel.copy(stage = UpdatePanelStage.READY)
            } catch (_: UpdateApkVerificationException) {
                panel = panel.copy(stage = UpdatePanelStage.ERROR, error = "This APK can't update the installed Ping.")
            } catch (_: IOException) {
                panel = panel.copy(stage = UpdatePanelStage.ERROR, error = "Couldn't download or verify the update.")
            } finally {
                if (staged == null) file?.delete()
                if (panel.stage == UpdatePanelStage.DOWNLOADING) panel = panel.copy(stage = UpdatePanelStage.AVAILABLE)
            }
        }
    }

    fun cancelDownload() {
        if (panel.stage == UpdatePanelStage.DOWNLOADING) task?.cancel()
    }

    fun install(launch: (UpdateApkHandoff) -> Boolean) {
        val file = staged ?: return
        val selected = offer ?: return
        if (busy()) return
        handoffBusy = true
        panel = panel.copy(error = null)
        task = viewModelScope.launch {
            try {
                val handoff = runInterruptible(Dispatchers.IO) { installer.prepare(file, UpdateApkExpectation(selected)) }
                canInstall = handoff is UpdateApkHandoff.Ready
                waitingForResult = launch(handoff)
                if (!waitingForResult) panel = panel.copy(error = "Tap again to continue.")
            } catch (_: UpdateApkVerificationException) {
                staged = null
                file.delete()
                panel = panel.copy(stage = UpdatePanelStage.ERROR, error = "The staged APK is missing or invalid. Download it again.")
            } catch (_: IOException) {
                panel = panel.copy(error = "Couldn't open Android's installer. Try again.")
            } catch (_: ActivityNotFoundException) {
                panel = panel.copy(error = "Android couldn't open the requested update screen.")
            } catch (_: SecurityException) {
                panel = panel.copy(error = "Android blocked the update screen. Check install permissions and try again.")
            } catch (_: IllegalStateException) {
                panel = panel.copy(error = "Return to Settings and try again.")
            } finally {
                if (!waitingForResult) handoffBusy = false
            }
        }
    }

    // Returning from Settings never launches the installer. The user must tap Install update.
    fun permissionReturned() {
        waitingForResult = false
        handoffBusy = false
        canInstall = installer.canRequestInstall()
    }

    fun installerReturned(result: Int) {
        permissionReturned()
        if (result == Activity.RESULT_OK) {
            // Android normally replaces this process. If it survives, don't report installation from an intent result.
            staged?.delete()
            staged = null
            check()
        } else if (panel.stage == UpdatePanelStage.READY) {
            panel = panel.copy(error = "Installation wasn't completed. Try Install update again.")
        }
    }

    private fun busy() = task?.isCompleted == false || handoffBusy

    override fun onCleared() {
        if (!waitingForResult) staged?.delete()
    }

    private companion object {
        const val STAGING_TTL_MS = 24 * 60 * 60 * 1000L
    }
}

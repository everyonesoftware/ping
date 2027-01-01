package com.everyonesoftware.ping

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val gmail by viewModels<GmailConnection>()
    private val accountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        gmail.accountResult(it.resultCode, it.data)
    }
    private val consentScreen = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        gmail.consentResult(it.resultCode, it.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep inbox contents out of Recents without blocking intentional screenshots.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        } else {
            window.addFlags(FLAG_SECURE)
        }
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xFFD4BCFF), primaryContainer = Color(0xFF422578),
                surface = Color(0xFF181521), surfaceVariant = Color(0xFF322C40),
            ) else lightColorScheme(
                primary = Color(0xFF5937BA), primaryContainer = Color(0xFFEDE5FD),
                onPrimaryContainer = Color(0xFF402284), surface = Color(0xFFFEFCFF),
                surfaceVariant = Color(0xFFF0EDF6), onSurface = Color(0xFF232037),
                onSurfaceVariant = Color(0xFF60596F),
            )
            LaunchedEffect(gmail.consent) {
                gmail.takeConsent()?.let {
                    try {
                        consentScreen.launch(IntentSenderRequest.Builder(it).build())
                    } catch (_: IllegalStateException) {
                        gmail.launchFailed()
                    }
                }
            }
            MaterialTheme(colorScheme = colors) {
                val updates = rememberPingUpdateSettings(this)
                PingApp(gmail, connectGmail = {
                    gmail.chooseAccount()?.let {
                        try {
                            accountPicker.launch(it)
                        } catch (_: ActivityNotFoundException) {
                            gmail.launchFailed()
                        }
                    }
                }, manageAccess = {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://myaccount.google.com/connections")))
                        true
                    } catch (_: ActivityNotFoundException) {
                        false
                    }
                }, updates = updates)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PingApp(
    gmail: GmailConnection, connectGmail: () -> Unit, manageAccess: () -> Boolean,
    updates: @Composable () -> Unit,
) {
    var settings by rememberSaveable { mutableStateOf(false) }
    val mailbox = gmail.mailbox
    if (!settings && mailbox != null) {
        key(mailbox.account) {
            GmailInbox(mailbox, isRefreshing = gmail.busy, refreshError = gmail.error, onRefresh = gmail::refresh,
                openSettings = { settings = true }, message = gmail.message, openMessage = gmail::openMessage,
                closeMessage = gmail::closeMessage)
        }
        return
    }

    BackHandler(settings) { settings = false }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (settings) "Settings" else "Ping", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (settings) IconButton(onClick = { settings = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back from settings")
                    }
                },
                actions = {
                    if (!settings) IconButton(onClick = { settings = true }) {
                        Icon(Icons.Default.Settings, "Settings")
                    }
                },
            )
        },
    ) { padding ->
        if (settings) PingSettings(gmail, connectGmail, manageAccess, Modifier.padding(padding), updates) { settings = false }
        else Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            val account = gmail.accountName
            if (account == null) {
                Text("All your messages and calls, in one place.", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Connect Gmail in Settings to see your recent email.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(account, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                if (gmail.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    gmail.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (gmail.retryDisconnect) {
                        TextButton(onClick = gmail::disconnect) { Text("Retry disconnect") }
                    } else {
                        TextButton(onClick = gmail::refresh) { Text("Try again") }
                    }
                }
            }
        }
    }
}

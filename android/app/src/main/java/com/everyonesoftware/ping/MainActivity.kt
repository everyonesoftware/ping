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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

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
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PingApp(gmail: GmailConnection, connectGmail: () -> Unit, manageAccess: () -> Boolean) {
    var sample by rememberSaveable { mutableStateOf(false) }
    var calls by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var inboxQuery by remember { mutableStateOf("") }
    var callsQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<Source?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var callbackName by rememberSaveable { mutableStateOf<String?>(null) }
    val mailbox = gmail.mailbox
    val threads = remember(sample, mailbox) {
        if (sample) SampleInbox.threads else timeline(emptyList(), mailbox?.events.orEmpty())
    }
    val selected = threads.firstOrNull { it.id == selectedId }
    val scope = if (calls) Source.CALL else filter
    val query = if (calls) callsQuery else inboxQuery
    val visible = remember(threads, scope, query) { filterInbox(threads, scope, query) }
    val focus = LocalFocusManager.current

    fun selectTab(showCalls: Boolean) {
        if (calls == showCalls) return
        focus.clearFocus()
        calls = showCalls
    }

    fun goBack() {
        when {
            settings -> settings = false
            selected != null -> selectedId = null
            calls -> selectTab(false)
            else -> {
                sample = false
                filter = null
                inboxQuery = ""
                callsQuery = ""
            }
        }
    }
    BackHandler(settings || sample || selected != null, onBack = ::goBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (settings || selected == null) Text(if (settings) "Settings" else "Ping", fontWeight = FontWeight.Bold) else Column {
                        Text(selected.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (calls) "Call history" else "Conversation", style = MaterialTheme.typography.labelMedium)
                    }
                },
                navigationIcon = {
                    if (settings || sample || selected != null) IconButton(onClick = ::goBack) {
                        val label = when {
                            settings -> "Back from settings"
                            selected != null && calls -> "Back to calls"
                            selected != null || calls -> "Back to inbox"
                            else -> "Exit sample inbox"
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, label)
                    }
                },
                actions = {
                    if (!settings && !sample && selected == null) IconButton(onClick = {
                        focus.clearFocus()
                        selectedId = null
                        inboxQuery = ""
                        settings = true
                    }) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
        bottomBar = {
            if (!settings && sample && selected == null) NavigationBar {
                NavigationBarItem(selected = !calls, onClick = { selectTab(false) }, icon = {
                    Icon(Icons.Default.Email, null)
                }, label = { Text("Inbox") }, modifier = Modifier.testTag("inbox-tab"))
                NavigationBarItem(selected = calls, onClick = { selectTab(true) }, icon = {
                    Icon(Icons.Default.Call, null)
                }, label = { Text("Calls") }, modifier = Modifier.testTag("calls-tab"))
            }
        },
    ) { padding ->
        if (settings) GmailSettings(gmail, connectGmail, manageAccess, Modifier.padding(padding)) { settings = false }
        else if (!sample && mailbox == null) Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("All your messages and calls, in one place.", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("Connect Gmail in Settings, or explore a fictional conversation.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            Button(onClick = { sample = true }) { Text("Explore sample inbox") }
        } else if (selected != null) {
            val events = if (calls) selected.events.filter { it.key.source == Source.CALL } else selected.events
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sample) item { SampleLabel() }
                items(events, key = { it.key.stableId }) { event -> Message(event, sample) { callbackName = selected.name } }
            }
        } else Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (sample) SampleLabel()
                Spacer(Modifier.height(5.dp))
                Text(if (calls) "Calls" else "Inbox", style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold)
                Text(when {
                    calls -> "Incoming, outgoing and missed calls"
                    sample -> "One conversation per person"
                    else -> "Recent Gmail · Read-only"
                },
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = query, onValueChange = { if (calls) callsQuery = it else inboxQuery = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) }, label = { Text(if (calls) "Search calls" else "Search conversations") },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("search"))
                if (sample && !calls) Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf(null) + Source.entries).forEach { source ->
                        FilterChip(selected = filter == source, onClick = { filter = source },
                            label = { Text(source?.label ?: "All") })
                    }
                } else Spacer(Modifier.height(8.dp))
            }
            if (visible.isEmpty()) Text(when {
                calls -> "No matching calls"
                !sample && threads.isEmpty() -> "No messages in your Gmail inbox"
                else -> "No matching conversations"
            },
                modifier = Modifier.padding(24.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                items(visible, key = { it.thread.id }) { result ->
                    InboxRow(result, sample) { selectedId = result.thread.id }
                    HorizontalDivider(Modifier.padding(start = 63.dp, end = 8.dp))
                }
            }
        }
    }
    callbackName?.let { name -> AlertDialog(onDismissRequest = { callbackName = null }, title = { Text("Call $name?") },
        text = { Text("No call will be placed.") }, confirmButton = {
            TextButton(onClick = { callbackName = null }) { Text("Close") }
        }) }
}

@Composable private fun SampleLabel() {
    Text("SAMPLE INBOX", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun InboxRow(result: InboxResult, sample: Boolean, open: () -> Unit) {
    val thread = result.thread
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Text(thread.name.split(' ').take(2).mapNotNull { it.firstOrNull() }.joinToString(""),
                color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(thread.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(displayTime(result.preview.time, sample), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(result.preview.subject ?: result.preview.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SourceName(result.preview.key.source)
        }
    }
}

@Composable
private fun SourceName(source: Source) {
    val dark = isSystemInDarkTheme()
    val color = when (source) {
        Source.EMAIL -> if (dark) Color(0xFFFFCB80) else Color(0xFF79521C)
        Source.SMS -> if (dark) Color(0xFF9FCAFF) else Color(0xFF285B9B)
        Source.WHATSAPP -> if (dark) Color(0xFF8FDCB2) else Color(0xFF216346)
        Source.CALL -> if (dark) Color(0xFFF7ABC8) else Color(0xFF82405A)
    }
    Text(source.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
}

@Composable
private fun Message(event: Event, sample: Boolean, callBack: () -> Unit) {
    val source = event.key.source
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (event.outgoing) Alignment.End else Alignment.Start) {
        Row(Modifier.padding(horizontal = 3.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SourceName(source)
            Text(displayTime(event.time, sample), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = RoundedCornerShape(14.dp), color = when {
            event.outgoing -> MaterialTheme.colorScheme.primaryContainer
            source == Source.CALL -> MaterialTheme.colorScheme.surface
            else -> MaterialTheme.colorScheme.surfaceVariant
        }, tonalElevation = if (source == Source.CALL) 2.dp else 0.dp) {
            if (source == Source.CALL) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(event.text, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                TextButton(onClick = callBack) { Text("Call back") }
            } else Column(Modifier.widthIn(max = 320.dp).padding(horizontal = 12.dp, vertical = 9.dp)) {
                event.subject?.let { Text(it, fontWeight = FontWeight.Bold) }
                Text(event.text)
            }
        }
    }
}

private fun displayTime(time: Long, sample: Boolean) = if (sample) "%d:%02d".format(time / 60, time % 60)
    else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

private object SampleInbox {
    private const val CAM_EMAIL = "camilla@example.invalid"
    private const val CAM_PHONE = "+12025550110"
    private const val ALEX_EMAIL = "alex@example.invalid"
    private const val MAYA_PHONE = "+12025550111"
    private const val SAM_PHONE = "+12025550112"
    private const val JORDAN_PHONE = "+12025550113"

    private fun sample(id: String, source: Source, address: String, minute: Long, text: String,
                       subject: String? = null, outgoing: Boolean = false) =
        Event(EventKey(source, "sample", id), address, minute, text, outgoing, subject)

    val threads = timeline(listOf(
        Person("cam", "Camilla", setOf(Endpoint(Source.EMAIL, CAM_EMAIL), Endpoint(Source.SMS, CAM_PHONE))),
        Person("alex", "Alex Rivera", setOf(Endpoint(Source.EMAIL, ALEX_EMAIL))),
        Person("maya", "Maya Chen", setOf(Endpoint(Source.CALL, MAYA_PHONE))),
        Person("sam", "Sam Patel", setOf(Endpoint(Source.SMS, SAM_PHONE))),
        Person("jordan", "Jordan Ellis", setOf(Endpoint(Source.WHATSAPP, JORDAN_PHONE))),
    ), listOf(
        sample("dinner", Source.EMAIL, CAM_EMAIL, 522, "Booked for 7 at Juniper.", "Friday dinner"),
        sample("ride", Source.SMS, CAM_PHONE, 545, "Want me to pick you up on the way?", outgoing = true),
        sample("missed", Source.CALL, CAM_PHONE, 558, "Missed call"),
        sample("patio", Source.WHATSAPP, CAM_PHONE, 576, "See you at 7?"),
        sample("sketches", Source.EMAIL, ALEX_EMAIL, 554, "I uploaded the new sketches.", "Sketches for the entryway"),
        sample("answered", Source.CALL, MAYA_PHONE, 538, "Incoming call · 4 min"),
        sample("coffee", Source.SMS, SAM_PHONE, 511, "I can grab coffee on the way."),
        sample("photos", Source.WHATSAPP, JORDAN_PHONE, 492, "I added photos from the hike."),
    ))
}

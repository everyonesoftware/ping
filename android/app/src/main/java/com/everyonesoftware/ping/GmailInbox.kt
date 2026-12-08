package com.everyonesoftware.ping

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GmailInbox(
    mailbox: GmailMailbox, isRefreshing: Boolean, refreshError: String?, onRefresh: () -> Unit, openSettings: () -> Unit,
) {
    // Keep the query and selected message key in memory, not in saved instance state.
    var query by remember(mailbox.account) { mutableStateOf("") }
    var selectedKey by remember(mailbox.account) { mutableStateOf<EventKey?>(null) }
    val selected = mailbox.events.firstOrNull { it.key == selectedKey }
    val inboxState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val zone = ZoneId.systemDefault()
    val groups = remember(mailbox, query, zone) {
        val term = query.trim()
        mailbox.events.filter { email ->
            email.address.contains(term, ignoreCase = true) || email.text.contains(term, ignoreCase = true) ||
                email.subject?.contains(term, ignoreCase = true) == true
        }.sortedWith(compareByDescending<Event> { it.time }.thenBy { it.key.originalId })
            .groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
    }
    fun back() { selectedKey = null }
    BackHandler(selected != null, onBack = ::back)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Ping", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                if (selected != null) IconButton(onClick = ::back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to inbox")
                }
            },
            actions = {
                if (selected == null) IconButton(onClick = openSettings) { Icon(Icons.Default.Settings, "Settings") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
    }) { padding ->
        val content = Modifier.fillMaxSize().padding(padding)
        if (selected == null) Column(content) {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search inbox") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("gmail-search"))
            if (refreshError != null) {
                Text(refreshError, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
            }
            PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().testTag("gmail-list"), state = inboxState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                    if (groups.isEmpty()) item(key = "inbox-top") {
                        Text(if (mailbox.events.isEmpty()) "No messages in your Gmail inbox" else "No matching emails",
                            Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    groups.forEach { (day, emails) ->
                        // Keep the top anchored to the newest section when a refresh prepends a date.
                        item(key = if (day == groups.keys.first()) "inbox-top" else "day:$day") {
                            Text(DateFormat.getDateInstance(DateFormat.LONG).format(Date(emails.first().time)),
                                Modifier.padding(start = 9.dp, top = 10.dp, bottom = 5.dp).semantics { heading() },
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(emails, key = { it.key.stableId }) { email ->
                            GmailRow(email) {
                                focus.clearFocus()
                                selectedKey = email.key
                            }
                        }
                    }
                }
            }
        } else key(selected.key) { GmailReader(selected, mailbox.account, content) }
    }
}

@Composable
private fun GmailAvatar(email: Event) {
    Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center) {
        Text(email.address.firstOrNull()?.uppercase() ?: "?", color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GmailRow(email: Event, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 9.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GmailAvatar(email)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(email.address.ifBlank { "Unknown sender" }, Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(email.time)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(email.subject ?: "(No subject)", style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (email.text.isNotBlank()) Text(email.text, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun GmailReader(email: Event, account: String, modifier: Modifier) {
    var showDetails by remember { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MESSAGE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold)
        Text(email.subject ?: "(No subject)", Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            GmailAvatar(email)
            Text(email.address.ifBlank { "Unknown sender" }, Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
        }
        HorizontalDivider()
        TextButton(onClick = { showDetails = !showDetails }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(if (showDetails) "Hide message details" else "Message details")
        }
        if (showDetails) Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Mailbox", style = MaterialTheme.typography.labelMedium)
                Text(account, style = MaterialTheme.typography.bodyMedium)
                Text("Received", style = MaterialTheme.typography.labelMedium)
                Text(DateFormat.getDateTimeInstance().format(Date(email.time)), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("Gmail preview · Full body not loaded", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Text(email.text.ifBlank { "No preview available." }, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

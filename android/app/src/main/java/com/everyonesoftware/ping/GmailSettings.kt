package com.everyonesoftware.ping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun PingSettings(
    gmail: GmailConnection, connect: () -> Unit, manageAccess: () -> Boolean, modifier: Modifier,
    updates: @Composable () -> Unit, openInbox: () -> Unit,
) {
    var browserError by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("Gmail", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Read recent inbox messages. Ping can't send or change your mail and keeps previews only in memory.")
        }
        gmail.accountName?.let { Text(it) }
        if (gmail.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        gmail.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Column {
            if (gmail.accountName == null) {
                Button(onClick = connect, enabled = !gmail.busy) { Text("Connect Gmail") }
            } else {
                if (gmail.mailbox != null) Button(onClick = openInbox, enabled = !gmail.busy) { Text("Open inbox") }
                if (!gmail.retryDisconnect) TextButton(onClick = gmail::refresh, enabled = !gmail.busy) {
                    Text(if (gmail.mailbox == null) "Try again" else "Refresh Gmail")
                }
                TextButton(onClick = gmail::disconnect, enabled = !gmail.busy) {
                    Text(if (gmail.retryDisconnect) "Retry disconnect" else "Disconnect Gmail")
                }
            }
        }
        Column {
            Text("Google may remember your approval after Ping closes.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { browserError = !manageAccess() }, enabled = !gmail.busy) { Text("Manage access in Google Account") }
            if (browserError) Text("Open myaccount.google.com/connections in a browser.")
        }
        HorizontalDivider()
        updates()
    }
}

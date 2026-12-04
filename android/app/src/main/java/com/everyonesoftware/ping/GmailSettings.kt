package com.everyonesoftware.ping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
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
internal fun GmailSettings(
    gmail: GmailConnection, connect: () -> Unit, manageAccess: () -> Boolean, modifier: Modifier, openInbox: () -> Unit,
) {
    var browserError by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Gmail", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Read recent inbox messages. Ping can't send or change your mail and keeps previews only in memory.")
        }
        gmail.accountName?.let { name -> item { Text(name) } }
        if (gmail.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        gmail.error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
        item {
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
        item {
            Text("Google may remember your approval after Ping closes.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { browserError = !manageAccess() }, enabled = !gmail.busy) { Text("Manage access in Google Account") }
            if (browserError) Text("Open myaccount.google.com/connections in a browser.")
        }
    }
}

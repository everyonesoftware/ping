package com.everyonesoftware.ping

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal fun rememberPingUpdateSettings(activity: ComponentActivity): @Composable () -> Unit {
    val installed = remember(activity) { installedPingVersion(activity) }
    return { InstalledVersion(installed.name) }
}
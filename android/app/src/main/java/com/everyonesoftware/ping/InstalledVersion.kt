package com.everyonesoftware.ping

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.content.pm.PackageInfoCompat

internal data class InstalledPingVersion(val name: String, val build: Long)

@Suppress("DEPRECATION") // The int-flags overload works back to minSdk.
internal fun installedPingVersion(context: Context): InstalledPingVersion {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return InstalledPingVersion(info.versionName ?: "Unknown", PackageInfoCompat.getLongVersionCode(info))
}

@Composable
internal fun InstalledVersion(version: String) {
    Text("Current Version: $version", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
}
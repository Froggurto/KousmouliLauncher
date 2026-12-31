package com.workspacehub.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** [onHome] asks Android for the change; the switch follows what the phone is really set to. */
@Composable
fun SettingsPanel(isDefaultHome: Boolean, onHome: (Boolean) -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text("Settings", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
    Row(
        Modifier.toggleable(isDefaultHome, role = Role.Switch, onValueChange = onHome).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Use as my home screen", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (isDefaultHome) "The Home button opens WorkspaceHub. To turn this off, pick another home app on the page Android shows."
                else "The Home button opens your other home app. Android asks you to confirm the change.",
                color = quiet, style = MaterialTheme.typography.bodyMedium,
            )
        }
        Switch(isDefaultHome, null)
    }
    val context = LocalContext.current
    Text("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}", Modifier.padding(24.dp), quiet, style = MaterialTheme.typography.bodyMedium)
}

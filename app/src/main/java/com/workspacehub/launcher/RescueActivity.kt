package com.workspacehub.launcher

import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Asks [MainActivity] to start with the plainest look. */
const val SAFE_MODE = "safe"

/** Offers a way out when the launcher is frozen. Runs in its own process, so it isn't frozen with it. */
class RescueActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)
        val stuck = intent.getStringExtra(STUCK) ?: "The launcher stopped responding"
        setContent {
            MaterialTheme(BlackScheme) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(8.dp)) {
                        Text("WorkspaceHub is frozen", style = MaterialTheme.typography.titleLarge)
                        Text("$stuck. Restarting it may help, and nothing you arranged is lost. Safe mode starts with a plain look, so you can undo a setting that causes this. You can also go back to your normal home screen.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Button({ restart(false) }, Modifier.fillMaxWidth()) { Text("Restart WorkspaceHub") }
                        OutlinedButton({ restart(true) }, Modifier.fillMaxWidth()) { Text("Restart in safe mode") }
                        OutlinedButton(::normalHome, Modifier.fillMaxWidth()) { Text("Use my normal home screen") }
                        TextButton(::finish, Modifier.fillMaxWidth()) { Text("Keep waiting") }
                    }
                }
            }
        }
    }

    /** Ends the frozen process. Android starts a fresh one when the launcher is next needed. */
    private fun end() = intent.getIntExtra(PID, 0).let { if (it > 0 && it != Process.myPid()) Process.killProcess(it) }

    private fun restart(safe: Boolean) {
        end()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(SAFE_MODE, safe))
        finish()
    }

    /** Only you can change the home app, on a page of Android's. */
    private fun normalHome() {
        end()
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        finish()
    }

    companion object {
        const val STUCK = "stuck"
        const val PID = "pid"
    }
}

package com.workspacehub.launcher

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    private val model: LauncherViewModel by viewModels()
    private var isDefaultHome by mutableStateOf(true)
    private var wasAway = false
    private var asked = 0L
    private val askForHome = registerForActivityResult(StartActivityForResult()) {
        // After a few refusals Android says no by itself without showing anything.
        if (it.resultCode != RESULT_OK && SystemClock.elapsedRealtime() - asked < 700) chooseHomeApp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        setContent {
            val look = model.look
            LaunchedEffect(look.backdrop) { apply(look) }
            WatchPhoneWallpaper { model.phoneTone = it }
            val tone = model.tone
            val light = model.light
            val black = look.backdrop == Backdrop.Black
            LaunchedEffect(light) {
                WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
            LauncherTheme(remember(tone, light, black) { tone?.scheme(light, black) ?: BlackScheme }, look.shine) { LauncherScreen(model, isDefaultHome, ::open, ::openInfo, ::setHome) }
        }
    }

    private fun apply(look: Look) {
        // Android draws the phone's wallpaper behind a window that asks for it and is see-through.
        if (look.backdrop == Backdrop.Phone) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawable(ColorDrawable(if (look.backdrop == Backdrop.Phone) android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK))
    }

    override fun onResume() {
        super.onResume()
        wasAway = false
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        isDefaultHome = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
    }

    override fun onStop() {
        super.onStop()
        wasAway = true
    }

    /**
     * The Home button was pressed. Coming back from an app lands on the workspace it was opened from or that waits behind it;
     * pressing again, or from anywhere else, goes to the home tab.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val waiting = model.panel is Panel.Grid
        if (!(wasAway && waiting)) model.show(Panel.Home)
    }

    private fun open(tile: Tile) {
        val opened = model.open(tile) {
            when (tile) {
                is Tile.App -> model.openApp(tile.key)
                // Android hands the link to an app that claims it, such as Claude, otherwise to the browser.
                is Tile.Link -> if (tile.project != null) { model.panel = Panel.Repository(model.projects.repo(tile.project!!), model.panel); true }
                else if (tile.chat != null) openChat(this, tile.chat!!, tile.url)
                else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tile.url))) }.isSuccess
            }
        }
        if (!opened) toast("That couldn't be opened. It may have been uninstalled.")
    }

    private fun openInfo(key: String) {
        if (!model.openInfo(key)) toast("That app may have been uninstalled.")
    }

    /**
     * Turning it on shows Android's own question. Android has no such question for giving it up, so
     * turning it off goes to the page where another home app is picked.
     */
    private fun setHome(on: Boolean) {
        val roles = if (on && Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java) else null
        if (roles?.isRoleAvailable(RoleManager.ROLE_HOME) != true) return chooseHomeApp()
        asked = SystemClock.elapsedRealtime()
        runCatching { askForHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }.onFailure { chooseHomeApp() }
    }

    private fun chooseHomeApp() {
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { toast("Open Settings and search for \"default home app\"") }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}

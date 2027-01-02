package com.workspacehub.launcher

import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.core.content.IntentCompat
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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model: LauncherViewModel by viewModels()
    private var isDefaultHome by mutableStateOf(true)
    private var wasAway = false
    private var asked = 0L
    private val settled = Runnable { model.back() }
    private val askForHome = registerForActivityResult(StartActivityForResult()) {
        // After a few refusals Android says no by itself without showing anything.
        if (it.resultCode != RESULT_OK && SystemClock.elapsedRealtime() - asked < 700) chooseHomeApp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        // The logo there is only for the moment before this.
        window.setBackgroundDrawableResource(android.R.color.black)
        receive(intent)
        if (intent?.getBooleanExtra(SAFE_MODE, false) == true) { intent.removeExtra(SAFE_MODE); model.beSafe(true) }
        setContent {
            val look = model.look
            LaunchedEffect(look.backdrop) { apply(look) }
            WatchPhoneWallpaper { model.phoneTone = it }
            val tone = model.tone
            val light = model.light
            val font = remember(look.font) { Fonts.family(this, look.font) }
            val skin = remember(look, tone, light, font, model.theme, model.wallpaper) { model.skin(font) }
            val darkWords = skin.pages?.takeIf { !model.panel.isOpen }?.let { it.words != Color.White } ?: light
            LaunchedEffect(darkWords) {
                WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = darkWords; isAppearanceLightNavigationBars = darkWords }
            }
            val scheme = remember(look, tone, light) { model.scheme }
            LaunchedEffect(model.symbolPaint) { model.redrawSymbols() }
            LaunchedEffect(model.appPaint) { model.repaintApps() }
            val minute by currentMinute()
            val dark = isSystemInDarkTheme()
            LaunchedEffect(minute.hour, dark, model.dusk, model.nightFrom, model.nightTo) { model.turnNight(model.isNight(minute.hour, dark)) }
            LaunchedEffect(minute) { model.redrawSymbols(Symbol.Clock.glyph) }
            // Shows the watchdog that animations still run.
            LaunchedEffect(Unit) {
                repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { withFrameNanos { }; Watchdog.pulse.page = SystemClock.uptimeMillis(); delay(1_000) } }
            }
            LauncherTheme(scheme, look.shine, skin, model.swatches, rememberGlass(look, model.wallpaper)) {
                CompositionLocalProvider(LocalPhoneWidgets provides model.widgets.takeIf { !model.safe }, LocalWhole provides model::wholeOf, LocalFaces provides model.icons) { LauncherScreen(model, isDefaultHome, ::open, ::openInfo, ::setHome) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.widgets.listen(true)
    }

    override fun onDestroy() {
        model.widgets.forget(this)
        super.onDestroy()
    }

    /** What to do once a widget's own settings close, with whether you saved them. */
    var onSetUp: ((Boolean) -> Unit)? = null

    // Android opens these settings itself and only answers here.
    @Deprecated("") override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(request, result, data)
        if (request == PhoneWidgets.SETTING_UP) { onSetUp?.invoke(result == RESULT_OK); onSetUp = null }
    }

    /** Takes a picture that was shared with WorkspaceHub. */
    private fun receive(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_SEND) return false
        val at = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        // Once is enough, also when the screen is set up again.
        intent.action = Intent.ACTION_MAIN
        lifecycleScope.launch {
            val picture = at?.let { withContext(Dispatchers.IO) { readPicture(this@MainActivity, it, 1440) } }
            if (picture != null) model.receive(picture) else toast("That picture couldn't be read.")
        }
        return true
    }

    private fun apply(look: Look) {
        // Android draws the phone's wallpaper behind a window that asks for it and is see-through.
        if (look.backdrop == Backdrop.Phone) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawable(ColorDrawable(if (look.backdrop == Backdrop.Phone) android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK))
    }

    override fun onResume() {
        super.onResume()
        wasAway = false
        Watchdog.pulse.begin(SystemClock.uptimeMillis())
        // Coming back by pressing Home says so just before or after this. Any other way counts once it has had time to.
        window.decorView.postDelayed(settled, 600)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        isDefaultHome = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
    }

    override fun onPause() {
        super.onPause()
        Watchdog.pulse.end()
        window.decorView.removeCallbacks(settled)
    }

    override fun onStop() {
        super.onStop()
        model.widgets.listen(false)
        wasAway = true
    }

    /**
     * The Home button was pressed. Coming back from an app lands on the page it was opened from or the workspace behind it;
     * pressing again goes to the home tab.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (receive(intent)) return
        model.home(wasAway)
    }

    private fun open(tile: Tile) {
        (tile as? Tile.Link)?.place?.let { return model.goTo(it) }
        window.decorView.removeCallbacks(settled)
        val opened = model.open(tile) {
            when (tile) {
                is Tile.App -> model.openApp(tile.key)
                is Tile.Folder -> false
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

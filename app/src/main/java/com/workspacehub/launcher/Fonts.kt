package com.workspacehub.launcher

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.SystemFonts
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** A font to choose. [key] is what is saved: "app:" and a file that comes with WorkspaceHub, "family:" and a name Android knows, or "file:" and a path. */
data class FontChoice(val title: String, val key: String?)

object Fonts {
    /** Fonts that come with WorkspaceHub. All may be used freely under the SIL Open Font License. */
    val own = listOf(
        "Nunito" to "nunito", "Manrope" to "manrope", "Space Grotesk" to "spacegrotesk", "Comfortaa" to "comfortaa", "Playfair Display" to "playfairdisplay",
        "JetBrains Mono" to "jetbrainsmono", "Caveat" to "caveat", "Orbitron" to "orbitron", "Press Start 2P" to "pressstart2p", "Pirata One" to "pirataone",
    ).map { (title, file) -> FontChoice(title, "app:$file") }

    private val families = listOf(
        "Serif" to "serif", "Typewriter" to "monospace", "Condensed" to "sans-serif-condensed", "Handwriting" to "cursive", "Casual" to "casual",
        "Small capitals" to "sans-serif-smallcaps", "Slab typewriter" to "serif-monospace", "Google Sans" to "google-sans", "One UI Sans" to "one-ui-sans", "OnePlus Sans" to "sys-sans-en",
    )

    /** The fonts on this phone that have the Latin alphabet. */
    fun onPhone(): List<FontChoice> {
        val named = families.filter { (_, name) -> Typeface.create(name, Typeface.NORMAL).let { it != Typeface.DEFAULT && it != Typeface.SANS_SERIF } }.map { (title, name) -> FontChoice(title, "family:$name") }
        val files = LinkedHashSet<File>()
        if (Build.VERSION.SDK_INT >= 29) runCatching { SystemFonts.getAvailableFonts().mapNotNullTo(files) { it.file } }
        // Phone makers keep theirs in places of their own.
        for (folder in listOf("/system/fonts", "/product/fonts", "/system_ext/fonts", "/my_product/fonts", "/data/fonts")) runCatching { File(folder).listFiles()?.let(files::addAll) }
        return named + choices(files)
    }

    /** One choice for each family among [files], leaving out other alphabets and picture fonts. */
    fun choices(files: Collection<File>): List<FontChoice> = files.filter { it.extension.lowercase() in setOf("ttf", "otf") }
        .filterNot { Regex("^NotoSans.+|^NotoSerif[A-Z].+|^NotoNaskh.+|Emoji|Symbol|Icon|Fallback|Clock|Math|Lohit", RegexOption.IGNORE_CASE).containsMatchIn(it.name) && !it.name.matches(Regex("Noto(Sans|Serif)-.*")) }
        .groupBy { it.nameWithoutExtension.substringBefore('-').substringBefore('[').removeSuffix("VF") }
        .map { (family, members) ->
            val best = members.minBy { file -> val name = file.nameWithoutExtension; when { name.endsWith("-Regular", true) -> 0; '-' !in name -> 1; "italic" in name.lowercase() -> 4; "Medium" in name -> 2; else -> 3 } }
            FontChoice(family.replace('_', ' ').replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").trim(), "file:${best.path}")
        }.filter { it.title.isNotEmpty() }.distinctBy { it.title.lowercase() }.sortedBy { it.title.lowercase() }

    /** Null for the phone's own font, or if the chosen one is gone or broken. */
    fun family(context: Context, key: String?): FontFamily? = runCatching {
        val name = key?.substringAfter(':') ?: return null
        val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
        when {
            key.startsWith("app:") -> FontFamily(weights.map { Font("fonts/$name.ttf", context.assets, it) })
            key.startsWith("family:") -> FontFamily(Typeface.create(name, Typeface.NORMAL))
            else -> {
                // Android crashes later on a file that isn't a font, so try it first.
                val file = File(name)
                if (!file.canRead() || Typeface.Builder(file).build() == null) return null
                FontFamily(weights.map { Font(file, it) })
            }
        }
    }.getOrNull()

    /** Copies a font file you picked into the launcher. Null if it isn't a font. */
    fun import(context: Context, from: Uri): String? = runCatching {
        val to = File(File(context.filesDir, "fonts").apply { mkdirs() }, "${System.currentTimeMillis()}.ttf")
        context.contentResolver.openInputStream(from)!!.use { input -> to.outputStream().use { input.copyTo(it) } }
        if (Typeface.Builder(to).build() == null) { to.delete(); null } else "file:${to.path}"
    }.getOrNull()
}

/** The same words in another font and size. */
fun Typography.with(family: FontFamily?, size: Float): Typography {
    if (family == null && size == 1f) return this
    fun TextStyle.own() = copy(fontFamily = family ?: fontFamily, fontSize = fontSize * size, lineHeight = lineHeight * size)
    return Typography(
        displayLarge.own(), displayMedium.own(), displaySmall.own(), headlineLarge.own(), headlineMedium.own(), headlineSmall.own(), titleLarge.own(), titleMedium.own(), titleSmall.own(),
        bodyLarge.own(), bodyMedium.own(), bodySmall.own(), labelLarge.own(), labelMedium.own(), labelSmall.own(),
    )
}

/** Chooses the font and size of everything the launcher writes. */
@Composable
fun FontPage(look: Look, onLook: (Look) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var broken by remember { mutableStateOf(false) }
    val phone by produceState(emptyList<FontChoice>()) { value = withContext(Dispatchers.IO) { Fonts.onPhone() } }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch { withContext(Dispatchers.IO) { Fonts.import(context, uri) }.let { broken = it == null; if (it != null) onLook(look.copy(font = it)) } }
    }
    FormPage("Font", onBack, keep = true) {
        Measure("Text size", look.textSize, .8f..1.4f, Steps.text) { onLook(look.copy(textSize = (it * 20).roundToInt() / 20f)) }
        Toggle("Shrink text to fit", "Titles, buttons and names that are too wide get smaller instead of being cut off.", look.fitText, 0.dp) { onLook(look.copy(fitText = it)) }
        @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        @Composable fun Choice(choice: FontChoice) {
            val family = remember(choice.key) { Fonts.family(context, choice.key) }
            Row(Modifier.fillMaxWidth().selectable(look.font == choice.key, role = Role.RadioButton) { onLook(look.copy(font = choice.key)) }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                RadioButton(look.font == choice.key, null)
                Text(choice.title, style = MaterialTheme.typography.titleMedium, fontFamily = family ?: FontFamily.Default)
            }
        }
        Choice(FontChoice("The phone's own font", null))
        Heading("Built in")
        for (choice in Fonts.own) Choice(choice)
        if (phone.isNotEmpty()) Heading("On this phone")
        for (choice in phone) Choice(choice)
        Heading("Your own")
        if (look.font?.startsWith("file:${context.filesDir}") == true) Choice(FontChoice("The font file you added", look.font))
        if (broken) Text("That file isn't a font Kousmouli can use.", color = MaterialTheme.colorScheme.error)
        SideButton({ picker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream")) }) { Text("Add a font file") }
        Text("Fonts from a phone maker's theme store are locked to its own apps. If you choose one in the phone's settings, \"The phone's own font\" follows it.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

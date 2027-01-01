package com.workspacehub.launcher

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

/** What an app needs to find someone. */
enum class Finds { Number, Name, Either, Mail, Link }

/** A way to reach someone. [packages] are the apps that can do it, best first; none means whichever the phone uses. */
enum class ChatApp(val title: String, val finds: Finds, color: Long, val hint: String, vararg val packages: String) {
    Call("Call", Finds.Number, 0xFF27A35A, "Asks you once, then calls straight away."),
    Text("Text", Finds.Number, 0xFF3E8EF0, "Opens your messages app."),
    Mail("Email", Finds.Mail, 0xFFD9483B, "Opens your email app."),
    WhatsApp("WhatsApp", Finds.Number, 0xFF1FA855, "Opens your chat by phone number.", "com.whatsapp", "com.whatsapp.w4b"),
    Messenger("Messenger", Finds.Name, 0xFF6A5CF5, "The username, or a link to their Facebook profile.", "com.facebook.orca"),
    Instagram("Instagram", Finds.Name, 0xFFD6408F, "The username, or a link to their profile.", "com.instagram.android"),
    Telegram("Telegram", Finds.Either, 0xFF2A9FD8, "A phone number or username.", "org.telegram.messenger", "org.telegram.messenger.web"),
    Viber("Viber", Finds.Number, 0xFF7360F2, "Opens your chat by phone number.", "com.viber.voip"),
    Signal("Signal", Finds.Number, 0xFF3A76F0, "A phone number, or the person's signal.me link.", "org.thoughtcrime.securesms"),
    Snapchat("Snapchat", Finds.Name, 0xFFE3C81B, "The username. This opens their profile, one tap from the chat.", "com.snapchat.android"),
    Discord("Discord", Finds.Name, 0xFF5865F2, "Their user ID, or a link to the chat copied from Discord.", "com.discord"),
    Teams("Teams", Finds.Mail, 0xFF5B5FC7, "Their work email.", "com.microsoft.teams"),
    Other("Other app", Finds.Link, 0xFF7C8792, "Paste a link to the chat or profile from any app.");

    val color = color.toInt()

    companion object {
        fun named(name: String?) = entries.find { it.name == name }
    }
}

/** A phone number with its country code, such as +35799123456, or null if it can't be one. [full] adds a missing code. */
fun international(number: String, full: (String) -> String?): String? {
    val plain = number.filter { it.isDigit() || it == '+' }.replaceFirst(Regex("^00"), "+")
    val whole = if (plain.startsWith("+")) plain else plain.ifEmpty { null }?.let(full)
    return whole?.takeIf { Regex("\\+[1-9]\\d{6,14}").matches(it) }
}

/** The username in [text], which may also be a link to one of [sites] with it at the end. */
private fun username(text: String, vararg sites: String): String? {
    val typed = text.trim()
    val name = if ('/' !in typed) typed.removePrefix("@") else {
        val link = Uri.parse(webLink(typed) ?: return null)
        if (link.host.orEmpty().lowercase().let { host -> sites.none { host == it || host.endsWith(".$it") } }) return null
        // Facebook's "share" links end in a code, not a name.
        if (link.pathSegments.firstOrNull() == "share") return null
        link.getQueryParameter("id") ?: link.pathSegments.lastOrNull { it.isNotEmpty() && it !in setOf("m", "t", "add") }?.removePrefix("@")
    }
    return name?.takeIf { Regex("[\\p{L}\\p{N}._-]{2,60}").matches(it) }
}

/** The link that opens a chat with [to] in this app, or null if [to] isn't enough to find someone. */
fun ChatApp.address(to: String, full: (String) -> String?): String? {
    val text = to.trim()
    fun digits() = international(text, full)?.drop(1)
    fun mail() = text.takeIf { Regex("[^\\s@/?&#]+@[^\\s@/?&#]+\\.[^\\s@/?&#.]{2,}").matches(it) }
    fun pasted(start: String) = text.takeIf { it.startsWith(start) && ' ' !in it }
    return when (this) {
        // A plain call works with a local number too.
        ChatApp.Call, ChatApp.Text -> text.filter { it.isDigit() || it in "+*#" }.takeIf { it.length >= 3 }?.let { (if (this == ChatApp.Call) "tel:" else "smsto:") + it.replace("#", "%23") }
        ChatApp.Mail -> mail()?.let { "mailto:$it" }
        ChatApp.WhatsApp -> pasted("https://wa.me/") ?: digits()?.let { "https://wa.me/$it" }
        ChatApp.Messenger -> username(text, "facebook.com", "m.me", "messenger.com", "fb.com")?.let { "https://m.me/$it" }
        ChatApp.Instagram -> username(text, "instagram.com", "ig.me")?.let { "https://ig.me/m/$it" }
        ChatApp.Telegram ->
            if (Regex("[+\\d][\\d\\s().-]{5,}").matches(text)) digits()?.let { "https://t.me/+$it" } else pasted("https://t.me/") ?: username(text, "t.me", "telegram.me")?.let { "https://t.me/$it" }
        ChatApp.Viber -> digits()?.let { "viber://chat?number=%2B$it" }
        ChatApp.Signal -> pasted("https://signal.me/#") ?: digits()?.let { "https://signal.me/#p/+$it" }
        ChatApp.Snapchat -> username(text, "snapchat.com")?.let { "https://www.snapchat.com/add/$it" }
        ChatApp.Discord -> pasted("https://discord.com/channels/@me/") ?: pasted("https://discord.com/users/") ?: text.takeIf { Regex("\\d{15,21}").matches(it) }?.let { "https://discord.com/users/$it" }
        ChatApp.Teams -> mail()?.let { "https://teams.microsoft.com/l/chat/0/0?users=${Uri.encode(it)}" }
        ChatApp.Other -> webLink(text) ?: text.takeIf { Regex("[a-zA-Z][a-zA-Z0-9+.-]*:\\S+").matches(it) && it.substringBefore(':').lowercase() !in setOf("intent", "file", "content", "javascript", "http", "https") }
    }
}

/** Adds this phone's own country code to a local number. */
fun Context.withCountryCode(number: String): String? {
    val phone = getSystemService(TelephonyManager::class.java)
    val country = listOfNotNull(phone?.simCountryIso, phone?.networkCountryIso, Locale.getDefault().country).firstOrNull { it.isNotBlank() } ?: return null
    return runCatching { PhoneNumberUtils.formatNumberToE164(number, country.uppercase(Locale.ROOT)) }.getOrNull()
}

/** Opens a chat in its own app, or in whatever else can if that app is missing. Returns false if nothing can. */
fun openChat(context: Context, app: ChatApp, address: String): Boolean {
    // Calls at once when allowed to. Android itself sends emergency numbers to the dialer.
    if (app == ChatApp.Call && context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED &&
        runCatching { context.startActivity(Intent(Intent.ACTION_CALL, Uri.parse(address))) }.isSuccess) return true
    val link = Intent(if (app == ChatApp.Call) Intent.ACTION_DIAL else if (app == ChatApp.Text || app == ChatApp.Mail) Intent.ACTION_SENDTO else Intent.ACTION_VIEW, Uri.parse(address))
    return (app.packages.map { Intent(link).setPackage(it) } + link).any { runCatching { context.startActivity(it) }.isSuccess }
}

/** Who is being added, and how to reach them. */
class ContactChoice(app: ChatApp, name: String, to: String) {
    var app by mutableStateOf(app)
    var name by mutableStateOf(name)
    var to by mutableStateOf(to)
    var problem by mutableStateOf<String?>(null)
}

/** Picks the app and the person. [installed] apps are offered first. [onPhoto] gets the contact's photo if Android hands it over. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactFields(choice: ContactChoice, installed: Set<String>, onApp: (ChatApp) -> Unit = {}, onPhoto: (Bitmap) -> Unit = {}) {
    val context = LocalContext.current
    val app = choice.app
    // Android's own picker shares only the one person you tap, so the app needs no access to your contacts.
    val picker = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) runCatching {
            context.contentResolver.query(uri, null, null, null, null)!!.use { row ->
                check(row.moveToFirst())
                fun text(column: String) = row.getColumnIndex(column).takeIf { it >= 0 }?.let(row::getString)?.ifBlank { null }
                choice.name = text(Phone.DISPLAY_NAME).orEmpty().take(30)
                choice.to = (if (app.finds == Finds.Mail) null else text(Phone.NORMALIZED_NUMBER)?.takeIf { it.startsWith("+") }) ?: text(Phone.NUMBER)!!
                text(Phone.PHOTO_URI)?.let { photo -> readPicture(context, Uri.parse(photo))?.let(onPhoto) }
                choice.problem = null
            }
        }.onFailure { choice.problem = "That contact couldn't be read." }
    }
    Text("Reach them with", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    val (here, missing) = ChatApp.entries.partition { it.packages.isEmpty() || it.packages.any(installed::contains) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in here + missing) Chip(option == app, { choice.app = option; choice.problem = null; onApp(option) }, { Text(option.title) })
    }
    Text(app.hint + if (app in missing) " It doesn't seem to be on this phone." else "", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (app.finds in setOf(Finds.Number, Finds.Either, Finds.Mail)) SideButton({
        val from = if (app.finds == Finds.Mail) Email.CONTENT_URI else Phone.CONTENT_URI
        runCatching { picker.launch(Intent(Intent.ACTION_PICK, from)) }.onFailure { choice.problem = "No contacts app was found." }
    }) { Text("Pick from your contacts") }
    OutlinedTextField(choice.name, { choice.name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
    val wrong = choice.to.isNotBlank() && app.address(choice.to, context::withCountryCode) == null
    OutlinedTextField(
        choice.to, { choice.to = it }, Modifier.fillMaxWidth(), singleLine = true, isError = wrong,
        label = { Text(when (app.finds) { Finds.Number -> "Phone number"; Finds.Name -> if (app == ChatApp.Discord) "User ID or link" else "Username"; Finds.Either -> "Phone number or username"; Finds.Mail -> "Email address"; Finds.Link -> "Link" }) },
        supportingText = if (!wrong) null else ({
            Text(when (app.finds) {
                Finds.Number, Finds.Either -> "Check the number. It may need its country code, such as +357."
                Finds.Name -> if (app == ChatApp.Discord) "This needs a long number or a discord.com link." else "This isn't a ${app.title} username or profile link."
                Finds.Mail -> "This isn't an email address."
                Finds.Link -> "This isn't a link."
            })
        }),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = when (app.finds) { Finds.Number -> KeyboardType.Phone; Finds.Mail -> KeyboardType.Email; Finds.Link -> KeyboardType.Uri; else -> KeyboardType.Text },
        ),
    )
    choice.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

/** Adds or changes a person's hexagon. */
@Composable
fun ContactForm(old: Tile.Link?, oldIcon: HexIcon?, installed: Set<String>, onSave: (Tile.Link, Picked?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val choice = remember {
        val app = ChatApp.named(old?.via) ?: ChatApp.entries.firstOrNull { it.packages.any(installed::contains) } ?: ChatApp.Call
        ContactChoice(app, old?.name.orEmpty(), old?.to.orEmpty())
    }
    val icon = remember { IconChoice(old?.color ?: choice.app.color, old?.icon, oldIcon) }
    val address = choice.app.address(choice.to, context::withCountryCode)
    FormPage(if (old == null) "Add a contact" else "Edit contact", onBack) {
        // The color follows the app until you choose one yourself.
        ContactFields(choice, installed, { app -> if (ChatApp.entries.any { it.color == icon.color }) icon.color = app.color }, { icon.take(Picked(it)) })
        ContactPhotoButton(choice.name, choice.to) { icon.take(Picked(it)) }
        IconPicker(icon, choice.name)
        MainButton(
            { address?.let { onSave(Tile.Link(choice.name.trim(), it, icon.color, icon.file, choice.app.name, choice.to.trim()), icon.picked) } },
            enabled = choice.name.isNotBlank() && address != null && !icon.busy,
        ) { Text(if (old == null) "Add" else "Save") }
    }
}

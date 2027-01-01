package com.workspacehub.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.PhoneLookup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun Context.canReadContacts() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

/** The picture the phone keeps for someone, found by their number or email address, or failing that by exactly this name. Chat apps can put pictures there too. */
fun contactPhoto(context: Context, name: String, to: String): Bitmap? {
    if (!context.canReadContacts()) return null
    val contacts = context.contentResolver
    fun find(at: Uri, id: String, where: String? = null, vararg args: String): List<Long> = runCatching {
        contacts.query(at, arrayOf(id), where, args.takeIf { it.isNotEmpty() }, null)?.use { rows -> buildList { while (rows.moveToNext()) add(rows.getLong(0)) } }
    }.getOrNull().orEmpty()
    val number = to.filter { it.isDigit() || it == '+' }
    val found = buildList {
        if ('@' in to) addAll(find(Uri.withAppendedPath(Email.CONTENT_LOOKUP_URI, Uri.encode(to.trim())), Email.CONTACT_ID))
        else if (number.length >= 5) addAll(find(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), PhoneLookup._ID))
        if (name.isNotBlank()) addAll(find(Contacts.CONTENT_URI, Contacts._ID, "${Contacts.DISPLAY_NAME_PRIMARY} = ? COLLATE NOCASE", name.trim()))
    }.distinct()
    return found.firstNotNullOfOrNull { id ->
        runCatching { Contacts.openContactPhotoInputStream(contacts, Uri.withAppendedPath(Contacts.CONTENT_URI, "$id"), true)?.use(BitmapFactory::decodeStream) }.getOrNull()
    }
}

/** Takes someone's picture from the phone's contacts. Android asks once whether that is fine. */
@Composable
fun ContactPhotoButton(name: String, to: String, onPhoto: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    fun look() = scope.launch {
        val photo = withContext(Dispatchers.IO) { contactPhoto(context, name, to) }
        note = if (photo == null) "Your contacts have no picture for ${name.ifBlank { "this person" }}." else null
        photo?.let(onPhoto)
    }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { yes -> if (yes) look() else note = "Without access to contacts, choose a picture yourself." }
    TextButton({ if (context.canReadContacts()) look() else ask.launch(Manifest.permission.READ_CONTACTS) }, enabled = name.isNotBlank() || to.isNotBlank()) { Text("Use their contact picture") }
    note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
}

package com.workspacehub.launcher

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType

const val WebsiteBlue = 0xFF3E8EF0.toInt()

/** Adds or changes a website or Claude artifact: its name, link and icon. */
@Composable
fun LinkForm(artifact: Boolean, old: Tile.Link?, oldIcon: HexIcon?, onSave: (Tile.Link, android.graphics.Bitmap?) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var link by remember { mutableStateOf(old?.url.orEmpty()) }
    val icon = remember { IconChoice(old?.color ?: if (artifact) CLAY else WebsiteBlue, old?.icon, oldIcon) }
    val url = if (artifact) claudeLink(link) else webLink(link)

    FormPage((if (old == null) "Add a " else "Edit ") + if (artifact) "Claude artifact" else "website", onBack) {
        OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        OutlinedTextField(
            link, { link = it }, Modifier.fillMaxWidth(), label = { Text("Link") }, singleLine = true, isError = link.isNotBlank() && url == null,
            supportingText = {
                Text(
                    when {
                        link.isNotBlank() && url == null -> if (artifact) "This needs to be a claude.ai link." else "This isn't a web address."
                        artifact -> "Paste the artifact's claude.ai link."
                        else -> "For example, wikipedia.org"
                    }
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        IconPicker(icon, name, offersSite = !artifact, site = url)
        Button(
            { url?.let { onSave(Tile.Link(name.trim(), it, icon.color, icon.file), icon.picture) } },
            enabled = name.isNotBlank() && url != null && !icon.busy,
        ) { Text(if (old == null) "Add" else "Save") }
    }
}

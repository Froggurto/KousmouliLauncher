package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp

/** What to do with a [picture] that came from another app, such as someone's picture from a chat. */
@Composable
fun SharedPage(picture: Bitmap, people: List<Person>, screen: Frame, onFace: (Person, Picked) -> Unit, onBackground: (Picked) -> Unit, onBack: () -> Unit) {
    var person by remember { mutableStateOf<Person?>(null) }
    var behind by remember { mutableStateOf(false) }
    FormPage("Use this picture", onBack) {
        Image(remember(picture) { picture.asImageBitmap() }, "Shared picture", Modifier.fillMaxWidth().heightIn(max = 260.dp))
        Text("For a person", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        if (people.isEmpty()) Text("People you add to a hexagon or widget show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (one in people) ListRow(one.name, { person = one }) { HexBadge(null, one.name, Color(ChatApp.WhatsApp.color), 44) }
        Text("For WorkspaceHub", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        ListRow("Background", { behind = true }) { GlyphBadge("photo") }
    }
    person?.let { to -> CropDialog(picture, Frame.Hexagon, onClose = { person = null }) { cut -> person = null; onFace(to, Picked(cut.of(picture, 640, 640), whole = picture, cut = cut)) } }
    if (behind) CropDialog(picture, screen, onClose = { behind = false }) { cut -> behind = false; screen.size(1920).let { (w, h) -> onBackground(Picked(cut.of(picture, w, h), whole = picture, cut = cut)) } }
}

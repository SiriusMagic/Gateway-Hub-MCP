package com.zirakusa.gatewayhub.assistant.attach

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/** The system pickers for «Adjuntar»: photos (no permission) and any file the person chooses (SAF). */
class AttachPickers(val image: () -> Unit, val file: () -> Unit)

/** Registered where the chat bar always is (not inside a menu, which closes before the picker answers). */
@Composable fun rememberAttachPickers(tray: AttachTray): AttachPickers {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { tray.add(resolver, it, scope, context.packageName) } }
    val doc = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.take(AttachRules.MAX_FILES).forEach { tray.add(resolver, it, scope, context.packageName) }
    }
    return remember(photo, doc) {
        AttachPickers({ photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            { doc.launch(arrayOf("text/*", "image/*", "application/json", "application/xml", "application/octet-stream")) })
    }
}

/** What waits to be sent: 80 dp thumbnails (radius 8) for images, a card with the name for text; × removes it. */
@Composable fun AttachmentStrip(tray: AttachTray) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tray.items.forEach { a ->
            Box(Modifier.size(80.dp).clip(RoundedCornerShape(8.dp)).background(HubColors.Raised)) {
                val bitmap = remember(a) { a.bytes?.let { b -> runCatching { BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 8 }) }.getOrNull() } }
                if (bitmap != null) Image(bitmap.asImageBitmap(), a.name, Modifier.size(80.dp), contentScale = ContentScale.Crop)
                else Column(Modifier.padding(8.dp)) {
                    Icon(Icons.Outlined.Description, null, Modifier.size(20.dp), tint = HubColors.Muted)
                    Text(a.name, Modifier.width(64.dp), color = HubColors.Text, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ tray.remove(a) }, Modifier.align(Alignment.TopEnd).size(28.dp)) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(HubColors.Background.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Close, stringResource(R.string.attach_remove, a.name), Modifier.size(14.dp), tint = HubColors.Text)
                    }
                }
            }
        }
    }
    tray.refused?.let { Text(stringResource(refusalText(it)), Modifier.padding(horizontal = 16.dp), color = HubColors.Bad, fontSize = 12.sp) }
}

fun refusalText(r: AttachRules.Refusal) = when (r) {
    AttachRules.Refusal.TOO_MANY -> R.string.attach_too_many
    AttachRules.Refusal.TOO_BIG -> R.string.attach_too_big
    AttachRules.Refusal.UNSUPPORTED -> R.string.attach_unsupported
    AttachRules.Refusal.EMPTY -> R.string.attach_empty
}

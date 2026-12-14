package com.zirakusa.gatewayhub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R

/*
 * «Estados y errores» (States.kt), the parts that wait: the silhouette of what is loading and «Sin conexión» while the
 * phone has no internet (DeepSeek, Hugging Face and the hub need it; the rest of Arka works on the phone).
 */

/** «Sin conexión» on top of the screen while [offline]; slides in and out. */
@Composable fun OfflineBanner(offline: Boolean, modifier: Modifier = Modifier,
                              message: String = stringResource(R.string.state_offline)) {
    val c = MaterialTheme.colorScheme
    AnimatedVisibility(offline, modifier, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Row(Modifier.fillMaxWidth().background(c.surfaceVariant).padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.CloudOff, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
            Text(message, color = c.onSurface, fontSize = 14.sp)
        }
    }
}

/** The banner fed by the phone's connection ([rememberOnline]; ACCESS_NETWORK_STATE is in the manifest). */
@Composable fun OfflineBanner(modifier: Modifier = Modifier, message: String = stringResource(R.string.state_offline)) {
    val online by rememberOnline()
    OfflineBanner(!online, modifier, message)
}

/** A block that breathes while its content loads: give it the size and shape of what is coming. */
@Composable fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val pulse by rememberInfiniteTransition(label = "skeleton")
        .animateFloat(.45f, .9f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
    Box(modifier.clip(shape).alpha(pulse).background(MaterialTheme.colorScheme.outline))
}

/** The silhouette of a list while it loads: [rows] lines with a round picture ([avatar] size, 0 for none) and two texts. */
@Composable fun SkeletonList(modifier: Modifier = Modifier, rows: Int = 6, avatar: Dp = 44.dp) {
    val loading = stringResource(R.string.state_loading)
    Column(modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = loading; progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(rows) { i ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (avatar > 0.dp) Skeleton(Modifier.size(avatar), CircleShape)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(Modifier.fillMaxWidth(if (i % 2 == 0) .7f else .55f).height(14.dp))
                    Skeleton(Modifier.fillMaxWidth(if (i % 2 == 0) .4f else .5f).height(11.dp))
                }
            }
        }
    }
}

/** The silhouette of cards (the hub's tabs) while they load: [rows] rounded blocks the height of a card. */
@Composable fun SkeletonCards(modifier: Modifier = Modifier, rows: Int = 3, height: Dp = 120.dp) {
    val loading = stringResource(R.string.state_loading)
    Column(modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = loading; progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(rows) { Skeleton(Modifier.fillMaxWidth().height(height), RoundedCornerShape(16.dp)) }
    }
}

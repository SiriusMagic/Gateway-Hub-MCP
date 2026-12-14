package com.zirakusa.gatewayhub.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R

/*
 * «Estados y errores», Arka's copy of the family's (familia/ui/States.kt): same API without the «Familia» prefix, with
 * Arka's own colours (MaterialTheme, set by HubTheme) and texts (res/values/states.xml). Rules:
 *  - Empty: say what goes here and what to do, with the action as a button when there is one.
 *  - Loading: the silhouette of what is coming (Skeleton…, Loading.kt), not a lone spinner, when it takes more than a blink.
 *  - Field: the error under the field it belongs to, as soon as the person can fix it; never only in a toast.
 *  - Failed: what happened in plain words and always a way out (onBack is required); «Reintentar» when it can help.
 *  - Offline: a thin banner on top while the phone has no internet, on the screens that use it (Loading.kt).
 */

/** What a screen is showing: the four states every list or page that loads something goes through. */
sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data object Empty : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    /** [reason] is for the person, already in Spanish; null shows the shared «Algo salió mal». */
    data class Failed(val reason: String? = null) : LoadState<Nothing>

    companion object {
        /** A loaded list: [Empty] when it has nothing, else [Ready]. */
        fun <T> of(items: List<T>): LoadState<List<T>> = if (items.isEmpty()) Empty else Ready(items)

        /** [Result] of a load: its list as [of], or [Failed] with [reason] of the failure. */
        fun <T> of(result: Result<List<T>>, reason: (Throwable) -> String? = { null }): LoadState<List<T>> =
            result.fold({ of(it) }, { Failed(reason(it)) })

        /** A list read in the background: [Loading] while it is still null, else as [of]. */
        fun <T> pending(items: List<T>?): LoadState<List<T>> = if (items == null) Loading else of(items)
    }
}

/** An empty screen that says what goes here and what to do: icon, title, one or two lines and the action, if any. */
@Composable fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier,
                           actionLabel: String? = null, onAction: (() -> Unit)? = null) =
    StateColumn(modifier) {
        val c = MaterialTheme.colorScheme
        StateIcon(icon, c.primary)
        StateTexts(title, message)
        if (actionLabel != null && onAction != null) Button(onAction, Modifier.padding(top = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)) { Text(actionLabel) }
    }

/**
 * Something failed («404 con salida»): what happened and a way out. [onBack] is required so no error is a dead end;
 * [onRetry] adds «Reintentar» when trying again can help (no connection, a hub that is back).
 */
@Composable fun ErrorState(onBack: () -> Unit, modifier: Modifier = Modifier,
                           title: String = stringResource(R.string.state_error_title),
                           message: String = stringResource(R.string.state_error_message),
                           icon: ImageVector = Icons.Outlined.ErrorOutline,
                           onRetry: (() -> Unit)? = null, backLabel: String = stringResource(R.string.state_back)) =
    StateColumn(modifier) {
        val c = MaterialTheme.colorScheme
        StateIcon(icon, c.error)
        StateTexts(title, message)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onBack, colors = ButtonDefaults.outlinedButtonColors(contentColor = c.onSurface)) { Text(backLabel) }
            if (onRetry != null) Button(onRetry, colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)) {
                Text(stringResource(R.string.state_retry))
            }
        }
    }

/** The error of one field, right under it, while there is one. Pair it with the field's isError. */
@Composable fun FieldError(message: String?, modifier: Modifier = Modifier) {
    val danger = MaterialTheme.colorScheme.error
    AnimatedVisibility(message != null, modifier, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Row(Modifier.padding(start = 4.dp, top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite; error(message.orEmpty()) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp), tint = danger)
            Text(message.orEmpty(), color = danger, fontSize = 13.sp)
        }
    }
}

/**
 * The right screen for [load]: the skeleton while loading, [empty] when there is nothing, the error with a way out when
 * it failed, else [content]. [errorTitle], [errorMessage] (when the failure has no reason) and [backLabel] fit the error
 * to the screen; left out, the shared «Algo salió mal» and «Volver».
 */
@Composable fun <T> LoadContent(load: LoadState<T>, onBack: () -> Unit, modifier: Modifier = Modifier,
                                onRetry: (() -> Unit)? = null,
                                loading: @Composable () -> Unit = { SkeletonList(modifier) },
                                empty: @Composable () -> Unit,
                                errorTitle: String = stringResource(R.string.state_error_title),
                                errorMessage: String = stringResource(R.string.state_error_message),
                                backLabel: String = stringResource(R.string.state_back),
                                content: @Composable (T) -> Unit) = when (load) {
    LoadState.Loading -> loading()
    LoadState.Empty -> empty()
    is LoadState.Failed -> ErrorState(onBack, modifier, title = errorTitle, message = load.reason ?: errorMessage,
        onRetry = onRetry, backLabel = backLabel)
    is LoadState.Ready -> content(load.value)
}

@Composable private fun StateColumn(modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }

@Composable private fun StateIcon(icon: ImageVector, tint: Color) =
    Box(Modifier.size(72.dp).clip(CircleShape).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(36.dp), tint = tint)
    }

@Composable private fun StateTexts(title: String, message: String) {
    val c = MaterialTheme.colorScheme
    Text(title, Modifier.semantics { heading() }, color = c.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Text(message, color = c.onSurfaceVariant, fontSize = 15.sp, textAlign = TextAlign.Center)
}

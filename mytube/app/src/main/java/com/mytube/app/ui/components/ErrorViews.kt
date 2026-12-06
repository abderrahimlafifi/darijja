package com.mytube.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mytube.app.BuildConfig
import com.mytube.app.domain.AppError

data class ErrorText(val icon: ImageVector, val title: String, val message: String)

fun AppError.describe(): ErrorText = when (this) {
    AppError.NoInternet -> ErrorText(
        Icons.Outlined.CloudOff, "No internet connection",
        "Check your Wi-Fi or mobile data and try again.",
    )
    is AppError.Unavailable -> ErrorText(Icons.Outlined.VideocamOff, "Video unavailable", reason)
    AppError.AgeRestricted -> ErrorText(
        Icons.Outlined.Lock, "Age-restricted video",
        "YouTube only shows this video to signed-in adults, so it can't be played without a Google account.",
    )
    AppError.Blocked -> ErrorText(
        Icons.Outlined.Block, "YouTube is limiting requests",
        "YouTube asked to confirm you're not a bot. Wait a few minutes or switch between Wi-Fi and mobile data, then retry.",
    )
    is AppError.ExtractorBroken -> ErrorText(
        Icons.Outlined.SystemUpdate, "Update the app",
        "YouTube changed something and this version can no longer read it. " +
            "Install a newer build of MyTube (with an updated NewPipeExtractor, currently " +
            "${BuildConfig.NEWPIPE_EXTRACTOR_VERSION}).",
    )
    is AppError.Unknown -> ErrorText(
        Icons.Outlined.ErrorOutline, "Something went wrong", detail ?: "Please try again.",
    )
}

@Composable
fun ErrorView(error: AppError, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val text = error.describe()
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(text.icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(text.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            text.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null && error !is AppError.AgeRestricted && error !is AppError.Unavailable) {
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
fun FullScreenError(error: AppError, onRetry: (() -> Unit)?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ErrorView(error, onRetry) }
}

@Composable
fun LoadingView(modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun EmptyView(title: String, message: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun LoadMoreFooter(loading: Boolean, error: AppError?, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(28.dp))
            error != null -> TextButton(onClick = onRetry) { Text("${error.describe().title}. Tap to retry") }
        }
    }
}

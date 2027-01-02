package com.jsquared.zaudio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.io.File

/**
 * Cover art loader for local file paths or remote URLs. Remote requests can carry
 * auth headers (e.g. Audiobookshelf Authorization). Coil 3.7.0 API.
 */
@Composable
fun CoverImage(
    coverUrl: String?,
    modifier: Modifier = Modifier,
    localCoverPath: String? = null,
    authHeaders: Map<String, String> = emptyMap(),
    contentDescription: String? = null,
    shape: Shape = MaterialTheme.shapes.medium,
    iconSize: Dp = 32.dp,
) {
    // The placeholder icon stays small and centred; it is never stretched to fill the cover.
    val resolvedIconSize = iconSize.coerceAtMost(48.dp)
    val context = LocalContext.current
    val model: Any? =
        remember(localCoverPath, coverUrl, authHeaders) {
            val local = localCoverPath?.takeIf { it.isNotBlank() }?.let(::File)
            when {
                local != null && local.exists() -> local
                !coverUrl.isNullOrBlank() -> {
                    val builder =
                        ImageRequest.Builder(context)
                            .data(coverUrl)
                            .crossfade(250)
                    if (authHeaders.isNotEmpty()) {
                        val headers =
                            NetworkHeaders.Builder().apply {
                                authHeaders.forEach { (k, v) -> set(k, v) }
                            }.build()
                        builder.httpHeaders(headers)
                    }
                    builder.build()
                }
                else -> null
            }
        }

    val placeholderBrush =
        Brush.linearGradient(
            colors =
                listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.secondaryContainer,
                ),
        )

    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .clip(shape)
                .background(placeholderBrush),
        contentAlignment = Alignment.Center,
    ) {
        if (model == null) {
            PlaceholderIcon(iconSize = resolvedIconSize)
        } else {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { PlaceholderIcon(iconSize = resolvedIconSize) },
                error = { PlaceholderIcon(iconSize = resolvedIconSize) },
                success = { SubcomposeAsyncImageContent() },
            )
        }
    }
}

@Composable
private fun PlaceholderIcon(iconSize: Dp) {
    Icon(
        imageVector = Icons.Rounded.AutoStories,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
        modifier = Modifier.size(iconSize),
    )
}

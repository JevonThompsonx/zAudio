package com.jsquared.zaudio.ui.components

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsquared.zaudio.ui.theme.AppUiStyle
import com.jsquared.zaudio.ui.theme.LocalAppUiStyle
import com.jsquared.zaudio.ui.theme.LocalLiquidGlassPalette

enum class PanelTone {
    CARD,
    QUIET,
    CARE,
    STOP,
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.CARD,
    onClick: (() -> Unit)? = null,
    spacing: androidx.compose.ui.unit.Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val shape = MaterialTheme.shapes.large
    val container: Color
    val border: BorderStroke?
    val tonalElevation = 0.dp
    val shadowElevation: androidx.compose.ui.unit.Dp

    if (uiStyle == AppUiStyle.LIQUID_GLASS) {
        container =
            when (tone) {
                PanelTone.CARD -> glass.glassFill
                PanelTone.QUIET -> glass.glassFillQuiet
                PanelTone.CARE -> glass.glassFillCare
                PanelTone.STOP -> glass.glassFillStop
            }
        border =
            BorderStroke(
                1.dp,
                Brush.verticalGradient(listOf(glass.glassHighlightTop, glass.glassHighlightBottom)),
            )
        shadowElevation = 0.dp
    } else {
        container =
            when (tone) {
                PanelTone.CARD -> MaterialTheme.colorScheme.surfaceContainerLow
                PanelTone.QUIET -> MaterialTheme.colorScheme.surfaceContainer
                PanelTone.CARE -> MaterialTheme.colorScheme.tertiaryContainer
                PanelTone.STOP -> MaterialTheme.colorScheme.errorContainer
            }
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        shadowElevation = 0.dp
    }

    val base = modifier.fillMaxWidth()
    val surfaceModifier =
        if (onClick != null) {
            base.clickable(onClick = onClick, role = Role.Button)
        } else {
            base
        }

    Surface(
        modifier = surfaceModifier,
        shape = shape,
        color = container,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

@Composable
fun GroupedRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val rowModifier =
        if (onClick != null) {
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick, role = Role.Button)
                .padding(horizontal = 4.dp, vertical = 12.dp)
        } else {
            modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 12.dp)
        }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Box(modifier = Modifier.padding(end = 16.dp)) { leading() }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Box { trailing() }
        }
    }
}

@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val colors =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) {
            ButtonDefaults.buttonColors(
                containerColor = glass.primaryGlassEnd,
                contentColor = glass.onPrimaryGlass,
                disabledContainerColor = glass.primaryGlassEnd.copy(alpha = 0.38f),
                disabledContentColor = glass.onPrimaryGlass.copy(alpha = 0.7f),
            )
        } else {
            ButtonDefaults.buttonColors()
        }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        colors = colors,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun QuietButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val border =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) {
            BorderStroke(1.dp, glass.glassHighlightBottom)
        } else {
            ButtonDefaults.outlinedButtonBorder(enabled = enabled)
        }
    OutlinedButton(
        onClick = onClick,
        // A long label or large text makes the button taller, never cut.
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        border = border,
        colors =
            if (uiStyle == AppUiStyle.LIQUID_GLASS) {
                ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            } else {
                ButtonDefaults.outlinedButtonColors()
            },
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    isError: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
) {
    val uiStyle = LocalAppUiStyle.current
    val glass = LocalLiquidGlassPalette.current
    val shape = MaterialTheme.shapes.medium
    val colors =
        if (uiStyle == AppUiStyle.LIQUID_GLASS) {
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = glass.glassFillInput,
                unfocusedContainerColor = glass.glassFillInput,
                disabledContainerColor = glass.glassFillQuiet,
                errorContainerColor = glass.glassFillStop,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = glass.glassHighlightBottom,
            )
        } else {
            OutlinedTextFieldDefaults.colors()
        }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        isError = isError,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        keyboardOptions = if (onDone != null) keyboardOptions.copy(imeAction = ImeAction.Done) else keyboardOptions,
        keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
        shape = shape,
        colors = colors,
    )
}

/** For names, addresses and secrets: the keyboard must not correct, suggest or remember them. */
fun exactText(type: KeyboardType): KeyboardOptions =
    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = type)

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(16.dp))
            PrimaryButton(label = actionLabel, onClick = onAction)
        }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    retryLabel: String = "Retry",
) {
    Panel(modifier = modifier, tone = PanelTone.STOP) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Something went wrong",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                if (onRetry != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    QuietButton(label = retryLabel, onClick = onRetry, icon = Icons.Filled.Refresh)
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Dismiss error",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
fun LoadingView(
    modifier: Modifier = Modifier,
    message: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        if (!message.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            QuietButton(label = actionLabel, onClick = onAction)
        }
    }
}

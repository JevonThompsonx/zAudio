package com.jsquared.zaudio.ui.screens.item

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector

/** One line of an item menu. Each one does what its label says. */
internal data class ItemMenuAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** A "more" button that opens a menu of [actions]. Nothing happens until a line is chosen. */
@Composable
internal fun ItemActionsMenu(
    contentDescription: String,
    actions: List<ItemMenuAction>,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = actions.isNotEmpty()) {
        Icon(Icons.Rounded.MoreVert, contentDescription = contentDescription)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(action.label) },
                leadingIcon = { Icon(action.icon, contentDescription = null) },
                onClick = {
                    open = false
                    action.onClick()
                },
            )
        }
    }
}

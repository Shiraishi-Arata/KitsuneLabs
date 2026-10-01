package com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.edit_widget

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.arata.kitsunelabs.ui.inputmap.keycodes.ControlEventKeyName
import com.arata.kitsunelabs.ui.layercontroller.event.ClickEvent
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableClickEventsProvider
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.ui.components.MarqueeText
import com.arata.kitsunelabs.launcher.ui.control.Keyboard
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutItem
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutTextItem
import com.arata.kitsunelabs.launcher.ui.theme.itemColor
import com.arata.kitsunelabs.launcher.ui.theme.onItemColor

/**
 * 按键事件编辑
 */
@Composable
fun KeyEventEdit(
    provider: ObservableClickEventsProvider,
    modifier: Modifier = Modifier,
    containerColor: Color = itemColor(false),
    contentColor: Color = onItemColor(),
) {
    var showKeyboard by remember { mutableStateOf(false) }
    val scrollState = rememberLazyListState()

    LazyColumn(
        modifier = Modifier
            .nonInteractiveScrollbar(
                state = scrollState.scrollIndicatorState!!,
                orientation = Orientation.Vertical,
            )
            .then(modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        state = scrollState,
    ) {
        item {
            InfoLayoutTextItem(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.control_editor_edit_event_key_new),
                onClick = {
                    showKeyboard = true
                },
                color = containerColor,
                contentColor = contentColor,
                showArrow = false
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        items(
            provider.clickEvents.filter { it.type == ClickEvent.Type.Key }
        ) { event ->
            EditKeyItem(
                modifier = Modifier.fillMaxWidth(),
                keyEvent = event,
                onDelete = {
                    provider.onRemoveEvent(event)
                },
                color = containerColor,
                contentColor = contentColor,
            )
        }
    }

    if (showKeyboard) {
        Keyboard(
            onDismissRequest = {
                showKeyboard = false
            },
            isTapMode = true,
            onTap = { selectedKey ->
                val event = ClickEvent(type = ClickEvent.Type.Key, key = selectedKey)
                provider.onAddEvent(event)
                showKeyboard = false
            }
        )
    }
}

@Composable
private fun EditKeyItem(
    modifier: Modifier = Modifier,
    keyEvent: ClickEvent,
    onDelete: () -> Unit,
    color: Color = itemColor(false),
    contentColor: Color = onItemColor(),
) {
    val name = remember(keyEvent.key) { ControlEventKeyName.getNameByKey(keyEvent.key) }

    InfoLayoutItem(
        modifier = modifier,
        onClick = {},
        color = color,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarqueeText(
                text = stringResource(R.string.control_editor_edit_event_key_value, name ?: keyEvent.key),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        IconButton(
            onClick = onDelete
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_delete_outlined),
                contentDescription = stringResource(R.string.generic_delete)
            )
        }
    }
}
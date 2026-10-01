package com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.edit_joystick

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableJoystickStyle
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.setting.enums.isLauncherInDarkTheme
import com.arata.kitsunelabs.launcher.ui.components.MarqueeText
import com.arata.kitsunelabs.launcher.ui.components.fadeEdge
import com.arata.kitsunelabs.launcher.ui.components.rememberDialogMaxHeight
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutItem
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutTextItem
import com.arata.kitsunelabs.launcher.ui.theme.cardColor
import com.arata.kitsunelabs.launcher.ui.theme.onCardColor
import com.arata.kitsunelabs.launcher.utils.string.isNotEmptyOrBlank

/**
 * 摇杆样式列表展示对话框
 */
@Composable
fun JoystickStyleListDialog(
    styles: List<ObservableJoystickStyle>,
    onEditStyle: (ObservableJoystickStyle) -> Unit,
    onCreate: () -> Unit,
    onClone: (ObservableJoystickStyle) -> Unit,
    onDelete: (ObservableJoystickStyle) -> Unit,
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
            usePlatformDefaultWidth = false
        )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .heightIn(max = rememberDialogMaxHeight())
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .padding(all = 3.dp)
                    .heightIn(max = (maxHeight - 6.dp).coerceAtMost(rememberDialogMaxHeight()))
                    .wrapContentHeight(),
                shadowElevation = 3.dp,
                color = cardColor(false),
                contentColor = onCardColor(),
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Column(
                    modifier = Modifier.padding(all = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MarqueeText(
                        text = stringResource(R.string.control_editor_edit_joystick_style_list),
                        style = MaterialTheme.typography.titleMedium
                    )

                    val itemModifier = Modifier.padding(horizontal = 2.dp)

                    if (styles.isNotEmpty()) {
                        val scrollState = rememberLazyListState()
                        LazyColumn(
                            modifier = Modifier
                                .fadeEdge(state = scrollState)
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .nonInteractiveScrollbar(
                                    state = scrollState.scrollIndicatorState!!,
                                    orientation = Orientation.Vertical,
                                )
                                .animateContentSize(),
                            state = scrollState,
                            contentPadding = PaddingValues(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(styles) { style ->
                                JoystickStyleItem(
                                    modifier = itemModifier,
                                    style = style,
                                    onClick = { onEditStyle(style) },
                                    onClone = { onClone(style) },
                                    onDelete = { onDelete(style) }
                                )
                            }
                        }
                    } else {
                        InfoLayoutTextItem(
                            modifier = Modifier.padding(vertical = 12.dp),
                            title = stringResource(R.string.control_editor_edit_joystick_style_list_empty),
                            onClick = onCreate
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilledTonalButton(
                            modifier = Modifier.weight(1f, fill = false),
                            onClick = onCreate
                        ) {
                            MarqueeText(text = stringResource(R.string.control_manage_create_new))
                        }
                        Spacer(Modifier.width(16.dp))
                        Button(
                            modifier = Modifier.weight(1f, fill = false),
                            onClick = onClose
                        ) {
                            MarqueeText(text = stringResource(R.string.generic_close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JoystickStyleItem(
    style: ObservableJoystickStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onClone: () -> Unit,
    onDelete: () -> Unit
) {
    val isDark = isLauncherInDarkTheme()
    val config = resolveThemeConfig(style, isDark)

    InfoLayoutItem(
        modifier = modifier,
        onClick = onClick
    ) {
        JoystickStylePreview(
            modifier = Modifier.size(50.dp),
            config = config
        )
        Spacer(modifier = Modifier.width(8.dp))

        MarqueeText(
            modifier = Modifier
                .padding(vertical = 8.dp)
                .weight(1f),
            text = style.name.takeIf { it.isNotEmptyOrBlank() } ?: stringResource(R.string.generic_unspecified),
            style = MaterialTheme.typography.bodyMedium
        )

        IconButton(
            onClick = onClone
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_copy_all_outlined),
                contentDescription = stringResource(R.string.generic_copy)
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

        Icon(
            modifier = Modifier
                .size(28.dp),
            painter = painterResource(R.drawable.ic_arrow_right_rounded),
            contentDescription = null
        )
    }
}

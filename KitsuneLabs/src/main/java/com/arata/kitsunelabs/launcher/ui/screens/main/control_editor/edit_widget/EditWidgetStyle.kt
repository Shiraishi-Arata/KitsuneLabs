package com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.edit_widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arata.kitsunelabs.ui.layercontroller.layout.RendererStyleBox
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableButtonStyle
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableNormalData
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableTextData
import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableWidget
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.setting.enums.isLauncherInDarkTheme
import com.arata.kitsunelabs.launcher.ui.base.BaseScreen
import com.arata.kitsunelabs.launcher.ui.components.MarqueeText
import com.arata.kitsunelabs.launcher.ui.screens.TitledNavKey
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutItem
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.InfoLayoutTextItem
import com.arata.kitsunelabs.launcher.utils.string.isNotEmptyOrBlank

/**
 * 为控件选择外观
 */
@Composable
fun EditWidgetStyle(
    screenKey: TitledNavKey,
    currentKey: TitledNavKey?,
    data: ObservableWidget,
    styles: List<ObservableButtonStyle>,
    openStyleList: () -> Unit
) {
    BaseScreen(
        screenKey = screenKey,
        currentKey = currentKey
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when (data) {
                is ObservableTextData -> {
                    MainContent(
                        styles = styles,
                        buttonStyle = data.buttonStyle,
                        onButtonStyleChanged = { data.buttonStyle = it },
                        openStyleList = openStyleList
                    )
                }
                is ObservableNormalData -> {
                    MainContent(
                        styles = styles,
                        buttonStyle = data.buttonStyle,
                        onButtonStyleChanged = { data.buttonStyle = it },
                        openStyleList = openStyleList
                    )
                }
            }
        }
    }
}

@Composable
private fun MainContent(
    styles: List<ObservableButtonStyle>,
    buttonStyle: String?,
    onButtonStyleChanged: (String?) -> Unit,
    openStyleList: () -> Unit
) {
    if (styles.isNotEmpty()) {
        LazyVerticalGrid(
            modifier = Modifier.fillMaxSize(),
            columns = GridCells.Adaptive(minSize = 120.dp)
        ) {
            items(styles) { style ->
                ChoseStyleItem(
                    modifier = Modifier.padding(all = 8.dp),
                    style = style,
                    selected = buttonStyle == style.uuid,
                    onSelectedChange = { selected ->
                        onButtonStyleChanged(if (selected) style.uuid else null)
                    }
                )
            }
        }
    } else {
        InfoLayoutTextItem(
            modifier = Modifier.padding(all = 24.dp),
            title = stringResource(R.string.control_editor_edit_style_config_empty),
            onClick = openStyleList
        )
    }
}

@Composable
private fun ChoseStyleItem(
    style: ObservableButtonStyle,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    InfoLayoutItem(
        modifier = modifier,
        onClick = {
            onSelectedChange(!selected)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RendererStyleBox(
                modifier = Modifier.size(50.dp),
                style = style,
                text = "abc",
                isDark = isLauncherInDarkTheme(),
                isPressed = false
            )
            Spacer(modifier = Modifier.height(4.dp))
            MarqueeText(
                modifier = Modifier.fillMaxWidth(),
                text = style.name.takeIf { it.isNotEmptyOrBlank() } ?: stringResource(R.string.generic_unspecified),
                textAlign = TextAlign.Center
            )
            RadioButton(
                selected = selected,
                onClick = {
                    onSelectedChange(!selected)
                }
            )
        }
    }
}
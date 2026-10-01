package com.arata.kitsunelabs.launcher.ui.screens.content.settings.layouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.setting.unit.StringSettingUnit
import com.arata.kitsunelabs.launcher.ui.components.OwnOutlinedTextField
import com.arata.kitsunelabs.launcher.ui.components.SingleLineTextCheck
import com.arata.kitsunelabs.launcher.ui.components.TitleAndSummary

@Composable
fun TextInputSettingsCard(
    value: String,
    title: String,
    position: CardPosition,
    modifier: Modifier = Modifier,
    outerShape: Dp = 28.dp,
    innerShape: Dp = 4.dp,
    summary: String? = null,
    onValueChange: (String) -> Unit = {},
    isError: Boolean = false,
    label: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    titleStyle: TextStyle = MaterialTheme.typography.titleSmall,
    summaryStyle: TextStyle = MaterialTheme.typography.labelSmall
) {
    SettingsCard(
        modifier = modifier,
        position = position,
        outerShape = outerShape,
        innerShape = innerShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(all = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TitleAndSummary(
                title = title,
                summary = summary,
                titleStyle = titleStyle,
                summaryStyle = summaryStyle
            )

            SingleLineTextCheck(
                text = value,
                onSingleLined = onValueChange
            )

            OwnOutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = value,
                textStyle = MaterialTheme.typography.labelMedium,
                onValueChange = onValueChange,
                isError = isError,
                label = label,
                supportingText = supportingText,
                prefix = prefix,
                suffix = suffix,
                singleLine = singleLine,
                minLines = minLines,
                shape = MaterialTheme.shapes.large
            )
        }
    }
}

@Composable
fun TextInputSettingsCard(
    unit: StringSettingUnit,
    title: String,
    position: CardPosition,
    modifier: Modifier = Modifier,
    outerShape: Dp = 28.dp,
    innerShape: Dp = 4.dp,
    summary: String? = null,
    label: String? = null,
    onValueChange: (String) -> Unit = {},
    isError: Boolean = false,
    supportingText: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    titleStyle: TextStyle = MaterialTheme.typography.titleSmall,
    summaryStyle: TextStyle = MaterialTheme.typography.labelSmall
) {
    TextInputSettingsCard(
        modifier = modifier,
        value = unit.state,
        title = title,
        position = position,
        outerShape = outerShape,
        innerShape = innerShape,
        summary = summary,
        onValueChange = { value ->
            unit.save(value)
            onValueChange(value)
        },
        isError = isError,
        label = {
            Text(text = label ?: stringResource(R.string.settings_label_ignore_if_blank))
        },
        supportingText = supportingText,
        prefix = prefix,
        suffix = suffix,
        singleLine = singleLine,
        minLines = minLines,
        titleStyle = titleStyle,
        summaryStyle = summaryStyle
    )
}
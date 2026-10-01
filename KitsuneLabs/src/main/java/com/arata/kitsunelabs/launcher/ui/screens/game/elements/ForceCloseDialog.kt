package com.arata.kitsunelabs.launcher.ui.screens.game.elements

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.ui.components.SimpleAlertDialog

sealed interface ForceCloseOperation {
    data object None : ForceCloseOperation
    /** 显示强制关闭对话框 */
    data object Show : ForceCloseOperation
}

@Composable
fun ForceCloseOperation(
    operation: ForceCloseOperation,
    onChange: (ForceCloseOperation) -> Unit,
    onForceClose: () -> Unit,
    text: String
) {
    when (operation) {
        ForceCloseOperation.None -> {}
        ForceCloseOperation.Show -> {
            SimpleAlertDialog(
                title = stringResource(R.string.game_button_force_close),
                text = text,
                onConfirm = onForceClose,
                onDismiss = {
                    onChange(ForceCloseOperation.None)
                }
            )
        }
    }
}
package com.arata.kitsunelabs.launcher.ui.screens.content

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.arata.kitsunelabs.launcher.context.readRawContent
import com.arata.kitsunelabs.launcher.setting.enums.isLauncherInDarkTheme
import com.arata.kitsunelabs.launcher.ui.base.BaseScreen
import com.arata.kitsunelabs.launcher.ui.code_editor.EditorState
import com.arata.kitsunelabs.launcher.ui.code_editor.SoraEditor
import com.arata.kitsunelabs.launcher.ui.code_editor.scheme.SchemeIDEADark
import com.arata.kitsunelabs.launcher.ui.code_editor.scheme.SchemeIDEALight
import com.arata.kitsunelabs.launcher.ui.screens.NormalNavKey
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import com.arata.kitsunelabs.launcher.viewmodel.ScreenBackStackViewModel
import io.github.rosemoe.sora.text.Content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LicenseScreen(
    key: NormalNavKey.License,
    backStackViewModel: ScreenBackStackViewModel
) {
    val context = LocalContext.current
    val isDark = isLauncherInDarkTheme()

    var editorState by remember { mutableStateOf<EditorState>(EditorState.Loading) }

    LaunchedEffect(key) {
        editorState = EditorState.Loading
        val content = withContext(Dispatchers.IO) {
            runCatching {
                context.readRawContent(key.raw)
            }.getOrElse { e ->
                Logger.warning("ViewLicense", "Unable to read R.raw license", e)
                e.message
            }
        }
        editorState = EditorState.Success(Content(content))
    }

    BaseScreen(
        screenKey = key,
        currentKey = backStackViewModel.mainScreen.currentKey
    ) { isVisible ->
        AnimatedVisibility(
            visible = isVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val scheme = remember(isDark) {
                if (isDark) SchemeIDEADark() else SchemeIDEALight()
            }

            SoraEditor(
                state = editorState,
                scheme = scheme,
                isReadOnly = true,
                onSaveClick = {}
            )
        }
    }
}
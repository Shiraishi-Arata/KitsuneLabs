package com.arata.kitsunelabs.launcher.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.arata.kitsunelabs.ui.guide.GuideHost
import com.arata.kitsunelabs.ui.layercontroller.layout.ControlLayout
import com.arata.kitsunelabs.ui.layercontroller.layout.loadLayoutFromFile
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.setting.AllSettings
import com.arata.kitsunelabs.launcher.ui.base.BaseAppCompatActivity
import com.arata.kitsunelabs.launcher.ui.guide.GuideKeys
import com.arata.kitsunelabs.launcher.ui.guide.NextTipLabel
import com.arata.kitsunelabs.launcher.ui.guide.rememberAppGuides
import com.arata.kitsunelabs.launcher.ui.screens.content.elements.Background
import com.arata.kitsunelabs.launcher.ui.screens.main.control_editor.ControlEditor
import com.arata.kitsunelabs.launcher.ui.theme.KitsuneLabsTheme
import com.arata.kitsunelabs.launcher.ui.theme.backgroundColor
import com.arata.kitsunelabs.launcher.ui.theme.onBackgroundColor
import com.arata.kitsunelabs.launcher.viewmodel.BackgroundViewModel
import com.arata.kitsunelabs.launcher.viewmodel.EditorViewModel
import dagger.hilt.android.AndroidEntryPoint
import java.io.File

private const val BUNDLE_CONTROL = "BUNDLE_CONTROL"

@AndroidEntryPoint
class ControlEditorActivity : BaseAppCompatActivity() {
    override fun isIgnoreNotch(): Boolean = AllSettings.gameFullScreen.getValue()

    override fun getTaskDescriptionTitle(): String = getString(R.string.control_manage_info_edit)

    /** 编辑器 */
    private val editorViewModel: EditorViewModel by viewModels()

    /**
     * 启动器背景内容管理 ViewModel
     */
    private val backgroundViewModel: BackgroundViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        /** 控制布局绝对路径 */
        val controlPath: String = intent.extras?.getString(BUNDLE_CONTROL) ?: return runFinish()
        /** 控制布局文件 */
        val controlFile: File = File(controlPath).takeIf { it.isFile && it.exists() } ?: return runFinish()
        /** 控制布局 */
        val layout: ControlLayout = runCatching {
            loadLayoutFromFile(controlFile)
        }.getOrNull() ?: return runFinish()

        //初始化控制布局
        editorViewModel.initLayout(layout)

        //绑定返回键按下事件，防止直接退出导致控制布局丢失所有变更
        //提醒用户保存并退出
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                editorViewModel.onBackPressed(context = this@ControlEditorActivity) {
                    this@ControlEditorActivity.finish()
                }
            }
        })

        setContent {
            KitsuneLabsTheme(
                backgroundViewModel = backgroundViewModel
            ) {
                val guides = rememberAppGuides()
                GuideHost(
                    guides.editorScreen,
                    nextTip = { NextTipLabel(it) }
                ) {
                    LaunchedEffect(Unit) {
                        guides.startOnce(GuideKeys.Editor)
                    }

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = backgroundColor(),
                        contentColor = onBackgroundColor()
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Background(
                                modifier = Modifier.fillMaxSize(),
                                viewModel = backgroundViewModel,
                                allowVideo = false
                            )

                            ControlEditor(
                                viewModel = editorViewModel,
                                targetFile = controlFile,
                                exit = {
                                    //已保存控制布局后进行的退出
                                    finish()
                                },
                                menuExit = {
                                    //菜单要求的直接退出，使用对话框让用户确认
                                    editorViewModel.showExitEditorDialog(
                                        context = this@ControlEditorActivity,
                                        onExit = {
                                            this@ControlEditorActivity.finish()
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 开启控制布局编辑器
 */
fun startEditorActivity(context: Context, file: File) {
    val intent = Intent(context, ControlEditorActivity::class.java).apply {
        putExtra(BUNDLE_CONTROL, file.absolutePath)
    }
    context.startActivity(intent)
}
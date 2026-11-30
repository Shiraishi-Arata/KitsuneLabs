package com.arata.kitsunelabs.launcher.viewmodel

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arata.kitsunelabs.launcher.game.launch.GameLaunchFlow
import com.arata.kitsunelabs.launcher.game.renderer.RendererInterface
import com.arata.kitsunelabs.launcher.game.version.installed.Version
import com.arata.kitsunelabs.launcher.game.version.installed.VersionsManager
import com.arata.kitsunelabs.launcher.ui.screens.content.elements.LaunchGameOperation
import com.arata.kitsunelabs.launcher.ui.screens.content.elements.QuickPlay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

class LaunchGameViewModel : ViewModel() {
    private val _launchFlow = MutableStateFlow<GameLaunchFlow?>(null)
    /**
     * 游戏启动流程
     */
    val launchFlow = _launchFlow.asStateFlow()

    private val _launchGameOperation = MutableStateFlow<LaunchGameOperation>(LaunchGameOperation.None)
    /**
     * 启动游戏操作状态
     */
    val launchGameOperation = _launchGameOperation.asStateFlow()

    /** 渲染器不兼容确认框的挂起续接 */
    private var rendererUnsupportedCont: Continuation<Boolean>? = null

    fun start(
        activity: Activity,
        version: Version,
        exitActivity: () -> Unit,
        submitError: (ErrorViewModel.ThrowableMessage) -> Unit,
        quickPlay: QuickPlay?,
        skipAccountRefresh: Boolean,
        ensureVulkanSupported: suspend (Version) -> Boolean = { true }
    ) {
        _launchFlow.update {
            GameLaunchFlow(viewModelScope).also {
                it.launch(
                    context = activity,
                    version = version,
                    exitActivity = exitActivity,
                    ensureVulkanSupported = ensureVulkanSupported,
                    onRendererUnsupported = ::waitForRendererConfirmation,
                    onRendererDeclined = ::cancel,
                    onError = { message ->
                        submitError(message)
                        cancel()
                    },
                    onReloginRequired = { account ->
                        activity.runOnUiThread {
                            updateOperation(
                                LaunchGameOperation.AccountRelogin(account, version, quickPlay)
                            )
                        }
                        cancel()
                    },
                    onRefreshFailed = { account, th ->
                        activity.runOnUiThread {
                            updateOperation(
                                LaunchGameOperation.AccountRefreshFailed(account, th, version, quickPlay)
                            )
                        }
                        cancel()
                    },
                    onComplete = {
                        _launchFlow.update { null }
                    },
                    skipAccountRefresh = skipAccountRefresh
                )
            }
        }
    }

    fun cancel() {
        _launchFlow.value?.cancel()
        _launchFlow.update { null }
    }

    /**
     * 尝试启动游戏
     */
    fun tryLaunch(
        version: Version? = null
    ) {
        if (launchGameOperation.value == LaunchGameOperation.None && _launchFlow.value == null) {
            updateOperation(
                LaunchGameOperation.TryLaunch(
                    version ?: VersionsManager.currentVersion.value
                )
            )
        }
    }

    /**
     * 快速启动（通过存档管理快速游玩存档）
     * @param saveName 存档文件名称
     */
    fun quickPlaySave(
        version: Version,
        saveName: String
    ) {
        if (launchGameOperation.value == LaunchGameOperation.None && _launchFlow.value == null) {
            updateOperation(
                LaunchGameOperation.TryLaunch(
                    version = version,
                    quickPlay = QuickPlay.Save(saveName),
                )
            )
        }
    }

    /**
     * 尝试启动游戏快速游玩服务器
     * @param address 服务器地址
     */
    fun tryPlayServer(address: String) {
        val version = VersionsManager.currentVersion.value ?: return
        quickPlayServer(version, address)
    }

    /**
     * 通过服务器列表快速游玩服务器
     * @param address 服务器地址
     */
    fun quickPlayServer(
        version: Version,
        address: String
    ) {
        if (launchGameOperation.value == LaunchGameOperation.None && _launchFlow.value == null) {
            updateOperation(
                LaunchGameOperation.TryLaunch(
                    version = version,
                    quickPlay = QuickPlay.Server(address),
                )
            )
        }
    }

    fun updateOperation(operation: LaunchGameOperation) {
        this._launchGameOperation.update { operation }
    }

    /**
     * 挂起展示渲染器不兼容确认框，等待用户选择
     * @return 用户选择忽略风险继续启动时为 `true`
     */
    suspend fun waitForRendererConfirmation(renderer: RendererInterface, version: Version): Boolean {
        return suspendCancellableCoroutine { continuation ->
            rendererUnsupportedCont = continuation
            updateOperation(LaunchGameOperation.UnsupportedRenderer(renderer, version))

            continuation.invokeOnCancellation {
                rendererUnsupportedCont = null
                updateOperation(LaunchGameOperation.None)
            }
        }
    }

    /** 用户在渲染器不兼容确认框选择忽略风险，继续启动 */
    fun confirmUnsupportedRenderer() = resumeRendererUnsupported(true)

    /** 用户在渲染器不兼容确认框选择取消，中止启动 */
    fun dismissUnsupportedRenderer() = resumeRendererUnsupported(false)

    private fun resumeRendererUnsupported(result: Boolean) {
        rendererUnsupportedCont?.resume(result)
        rendererUnsupportedCont = null
        updateOperation(LaunchGameOperation.None)
    }
}
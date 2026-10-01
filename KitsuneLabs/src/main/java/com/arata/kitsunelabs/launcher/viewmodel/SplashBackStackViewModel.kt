package com.arata.kitsunelabs.launcher.viewmodel

import androidx.lifecycle.ViewModel
import com.arata.kitsunelabs.launcher.ui.screens.NestedNavKey

class SplashBackStackViewModel: ViewModel() {
    /** 启动屏幕 */
    val splashScreen = NestedNavKey.Splash()
}
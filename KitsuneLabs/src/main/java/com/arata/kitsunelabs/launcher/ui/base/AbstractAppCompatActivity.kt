package com.arata.kitsunelabs.launcher.ui.base

import android.os.Bundle
import androidx.annotation.CallSuper
import androidx.appcompat.app.AppCompatActivity
import com.arata.kitsunelabs.launcher.context.GlobalContext

abstract class AbstractAppCompatActivity : AppCompatActivity() {
    @CallSuper
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GlobalContext = this
    }
}
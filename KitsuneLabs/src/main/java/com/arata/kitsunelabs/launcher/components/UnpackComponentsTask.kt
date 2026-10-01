package com.arata.kitsunelabs.launcher.components

import android.content.Context
import com.arata.kitsunelabs.launcher.path.PathManager

class UnpackComponentsTask(context: Context, val component: Components) : UnpackSingleTask(
    context = context,
    rootDir = PathManager.DIR_COMPONENTS,
    assetsDirName = component.assetsDir,
    fileDirName = component.component
)
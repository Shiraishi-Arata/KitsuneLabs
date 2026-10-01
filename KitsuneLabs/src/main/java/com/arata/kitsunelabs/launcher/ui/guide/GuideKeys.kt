package com.arata.kitsunelabs.launcher.ui.guide

import com.arata.kitsunelabs.ui.guide.GuideKey

/** 启动器各类引导 */
sealed interface GuideKeys : GuideKey {
    /** 一组引导（一条引导流的身份），用于跨层启动事件与进度存储 */
    sealed interface Keys

    /** 主界面引导 */
    data object Main : Keys {
        sealed interface Step : GuideKey {
            /** 添加账号入口 */
            data object Account : Step
            /** 版本列表入口 */
            data object VersionList : Step
            /** 可长按拖动换边的操作菜单卡片 */
            data object CardDrag : Step
            /** 卡片化自定义主界面引导 */
            data object CardTip : Step
        }
    }

    /** 控制布局编辑器的引导 */
    data object Editor : Keys {
        sealed interface Step : GuideKey {
            /** 悬浮菜单 */
            data object MenuBall : Step
            /** 控件层列表 */
            data object LayerList : Step
            /** 创建控件层 */
            data object CreateLayer : Step
            /** 创建控件 */
            data object AddButtons : Step
            /** 创建控件样式 */
            data object AddStyles : Step
            /** 预览控制布局 */
            data object Preview : Step
            /** 保存 */
            data object Save : Step
        }
    }
}
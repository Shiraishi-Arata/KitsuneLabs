package com.arata.kitsunelabs.ui.layercontroller.observable

/**
 * 控件的交互行为模型
 */
sealed class InteractionBehavior {
    /**
     * 手指移出控件边界时是否自动释放
     */
    abstract val releaseOnOutOfBounds: Boolean

    /**
     * 是否允许其他控件的指针滑动进入本控件
     */
    abstract val canBeSwipedTo: Boolean

    /**
     * 当本控件处于活跃状态时，是否阻止滑动链向其他控件传播
     */
    abstract val blocksSwipeChain: Boolean



    /**
     * 普通按钮
     * 按下保持，松开释放，不参与滑动联动
     */
    data object Press : InteractionBehavior() {
        override val releaseOnOutOfBounds: Boolean get() = false
        override val canBeSwipedTo: Boolean get() = false
        override val blocksSwipeChain: Boolean get() = false
    }

    /**
     * 可滑动按钮
     * 移出边界自动释放，支持滑动联动
     */
    data object Swipable : InteractionBehavior() {
        override val releaseOnOutOfBounds: Boolean get() = true
        override val canBeSwipedTo: Boolean get() = true
        override val blocksSwipeChain: Boolean get() = false
    }

    /**
     * 可切换按钮：
     * 点击切换开/关，不可滑动联动,活跃时阻止滑动链传播
     */
    data object Toggle : InteractionBehavior() {
        override val releaseOnOutOfBounds: Boolean get() = false
        override val canBeSwipedTo: Boolean get() = false
        override val blocksSwipeChain: Boolean get() = true
    }

    companion object {
        fun from(isSwipple: Boolean, isToggleable: Boolean): InteractionBehavior = when {
            isToggleable -> Toggle
            isSwipple -> Swipable
            else -> Press
        }
    }
}

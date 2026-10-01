package com.arata.kitsunelabs.ui.layercontroller.observable

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.unit.IntSize
import com.arata.kitsunelabs.ui.layercontroller.data.ButtonPosition
import com.arata.kitsunelabs.ui.layercontroller.data.ButtonSize
import com.arata.kitsunelabs.ui.layercontroller.data.VisibilityType
import com.arata.kitsunelabs.ui.layercontroller.event.EventHandler

/**
 * 可观察的控件包装基类
 */
abstract class ObservableWidget {
    /**
     * 编辑模式中，是否正在编辑位置
     */
    var isEditingPos by mutableStateOf(false)

    /**
     * 编辑模式中，记录实时偏移量
     */
    var movingOffset by mutableStateOf(Offset.Zero)

    /**
     * 控件的内部渲染大小
     */
    internal var internalRenderSize by mutableStateOf(IntSize.Zero)

    /**
     * 组件的内部渲染位置属性
     */
    internal abstract val internalRenderPosition: ButtonPosition

    /**
     * 存入内部渲染位置属性
     */
    internal abstract fun putRenderPosition(position: ButtonPosition)

    /**
     * 组件的样式 ID
     */
    internal abstract val styleId: String?

    /**
     * 组件的大小属性
     */
    internal abstract val widgetSize: ButtonSize

    /**
     * 存入组件的大小属性
     */
    internal abstract fun putWidgetSize(size: ButtonSize)

    /**
     * 控件的交互行为模型
     */
    abstract val behavior: InteractionBehavior

    /**
     * 确认该组件是否可以响应触摸事件
     */
    open fun canTouch(): Boolean = true

    /**
     * 为该控件提供触摸事件处理的 Modifier
     * 每个控件通过自己的 pointerInput 独立处理触摸事件
     * @param onOccupiedPointer 当占用一个指针时回调，用于隔离指针
     * @param onReleasePointer 当释放一个指针时回调
     */
    open fun Modifier.touchModifier(
        pointerEventBus: PointerEventBus,
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>,
        screenSize: IntSize,
        onOccupiedPointer: (PointerId) -> Unit = {},
        onReleasePointer: (PointerId) -> Unit = {}
    ): Modifier = this

    /**
     * Compose 树开始布局时
     */
    abstract fun onCompositionStart(eventHandler: EventHandler?)

    /**
     * Compose 树结束布局时
     */
    abstract fun onCompositionDispose(eventHandler: EventHandler?)

    /**
     * 获取该组件可见类型
     */
    abstract fun onCheckVisibilityType(): VisibilityType

    /**
     * 判断该组件是否支持深度触摸检测和取最深操作
     */
    abstract fun supportsDeepTouchDetection(): Boolean

    /**
     * 检查是否要处理这个触摸事件
     * @return 是否可以处理
     */
    abstract fun canProcess(): Boolean

    /**
     * 响应触摸事件
     * @param allLayers 当前所有可观察控制层
     * @param activeWidgets 当前指针活动中的组件
     * @param addThis 标记组件在该指针活动
     * @param consumeEvent 是否要求标记消费事件
     */
    abstract fun onTouchEvent(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>,
        activeWidgets: List<ObservableWidget>,
        addThis: () -> Unit,
        consumeEvent: (Boolean) -> Unit
    )

    /**
     * 用于判断组件是否支持 移出边界即视为松开 的交互行为
     */
    abstract fun isReleaseOnOutOfBounds(): Boolean

    /**
     * 手指回到组件内
     * @param allLayers 当前所有可观察控制层
     */
    abstract fun onPointerBackInBounds(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>
    )

    /**
     * 响应松开触摸事件
     * @param allLayers 当前所有可观察控制层
     */
    abstract fun onReleaseEvent(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>
    )
}
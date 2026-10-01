package com.arata.kitsunelabs.ui.layercontroller.observable

interface Packable<E> {
    /**
     * @return 打包后的对象，类型为 [E]
     */
    fun pack(): E

    /**
     * @return 对象自上次检查以来是否被修改过，否则为`false`
     */
    fun isModified(): Boolean
}
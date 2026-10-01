package com.arata.kitsunelabs.launcher.game.input

import android.view.KeyEvent
import android.view.MotionEvent
import com.arata.kitsunelabs.ui.inputmap.keycodes.LwjglGlfwKeycode
import org.lwjgl.glfw.CallbackBridge

object LWJGLCharSender : CharacterSenderStrategy {
    override fun sendBackspace() {
        CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_BACKSPACE.toInt(), '\u0008', 0, 0, true)
        CallbackBridge.sendKeycode(LwjglGlfwKeycode.GLFW_KEY_BACKSPACE.toInt(), '\u0008', 0, 0, false)
    }

    override fun sendEnter() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ENTER.toInt())
    }

    override fun sendTab() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_TAB.toInt())
    }

    override fun sendLeft() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_LEFT.toInt())
    }

    override fun sendRight() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_RIGHT.toInt())
    }

    override fun sendUp() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_UP.toInt())
    }

    override fun sendDown() {
        CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_DOWN.toInt())
    }

    override fun sendChar(character: Char) {
        // 按键与字符成对发送：lwjglx 系 LWJGL2 兼容层将字母等 keydown 暂存，
        // 待 charMods 事件合并后才投给游戏，只发字符无法驱动按键绑定
        val index = EfficientAndroidLWJGLKeycode.getIndexByKey(
            EfficientAndroidLWJGLKeycode.getAndroidKeycode(character)
        )
        if (index < 0) {
            CallbackBridge.sendChar(character, 0)
            return
        }
        val keycode = EfficientAndroidLWJGLKeycode.getValueByIndex(index).toInt()
        CallbackBridge.sendKeycode(keycode, character, 0, CallbackBridge.getCurrentMods(), true)
        CallbackBridge.sendKeycode(keycode, character, 0, CallbackBridge.getCurrentMods(), false)
    }

    override fun sendOther(key: KeyEvent) {
        EfficientAndroidLWJGLKeycode.getIndexByKey(key.keyCode)
            .takeIf { it >= 0 }
            ?.let { index ->
                EfficientAndroidLWJGLKeycode.execKey(key, index)
            }
    }

    override fun sendCopy() {
        // Ignore
    }

    override fun sendCut() {
        // Ignore
    }

    override fun sendPaste() {
        // Ignore
    }

    override fun sendSelectAll() {
        // Ignore
    }

    override fun sendModifierShift(press: Boolean) {
        val keycode = LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT.toInt()
        CallbackBridge.sendKeyPress(keycode, CallbackBridge.getCurrentMods(), press)
        CallbackBridge.setModifiers(keycode, press)
    }

    override fun sendModifierCtrl(press: Boolean) {
        val keycode = LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL.toInt()
        CallbackBridge.sendKeyPress(keycode, CallbackBridge.getCurrentMods(), press)
        CallbackBridge.setModifiers(keycode, press)
    }

    /**
     * 获取 LWJGL 鼠标点击事件
     */
    fun getMouseButton(button: Int): Short? {
        return when (button) {
            MotionEvent.BUTTON_PRIMARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT
            MotionEvent.BUTTON_SECONDARY, MotionEvent.BUTTON_STYLUS_SECONDARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT
            MotionEvent.BUTTON_TERTIARY -> LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE
            else -> null
        }
    }
}
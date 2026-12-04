package com.arata.kitsunelabs.launcher.setting

import com.arata.kitsunelabs.launcher.R

/* 録画フレームの最大辺。0 ならゲームの元サイズのまま。 */
enum class RecorderResolution(val labelRes: Int, val maxDimension: Int) {
    NATIVE(R.string.recorder_resolution_native, 0),
    P480(R.string.recorder_resolution_480p, 480),
    P720(R.string.recorder_resolution_720p, 720),
    P1080(R.string.recorder_resolution_1080p, 1080)
}

enum class RecorderFrameRate(val labelRes: Int, val fps: Int) {
    FPS15(R.string.recorder_fps_15, 15),
    FPS30(R.string.recorder_fps_30, 30),
    FPS60(R.string.recorder_fps_60, 60)
}

object RecorderSettings : SettingsRegistry() {
    /** MP4 is the primary output; disable it only for AI-only screen sharing. */
    val saveVideo = boolSetting("recorderSaveVideo", true)
    val resolution = enumSetting("recorderResolution", RecorderResolution.P720)
    val frameRate = enumSetting("recorderFrameRate", RecorderFrameRate.FPS30)
    val bitrateMbps = intSetting("recorderBitrateMbps", 6, 1..40)
}

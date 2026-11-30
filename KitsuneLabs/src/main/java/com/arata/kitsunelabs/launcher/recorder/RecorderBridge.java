package com.arata.kitsunelabs.launcher.recorder;

import com.arata.kitsunelabs.launcher.bridge.NativeLibraryLoader;

/**
 * ビルトインレコーダーの JNI 境界。
 *
 * native 側がフレームの準備ができたら描画スレッドで {@link #onFrame(byte[], int, int)} を呼ぶ。
 * コピーするのはゲームの GL フレームバッファだけだから、タッチ操作のボタンも IME も
 * Android の UI も録画には入らない。
 */
public final class RecorderBridge {
    private RecorderBridge() {
    }

    static {
        // LoggerBridge とかが先に読み込んでても問題ない。
        NativeLibraryLoader.loadPojavLib();
    }

    /* 読み取り設定。maxDimension が 0 以下ならゲームの元サイズのまま。 */
    public static native boolean nativeConfigure(int maxDimension, int fps);

    /* フレーム取得のオンオフ。 */
    public static native void nativeSetRecording(boolean enabled);

    /* 0 なら OK。エラーコードは recorder_bridge.c を見ろ。 */
    public static native int nativeGetLastError();

    /* 直近フレームのサイズを「幅 << 16 | 高さ」で返す。 */
    public static native int nativeGetLastFrameSize();

    /* キューに積んだフレーム数。デバッグ用。 */
    public static native int nativeGetCapturedFrames();

    /** native（libpojavexec）から描画スレッドで呼ばれる。 */
    public static void onFrame(byte[] nv12, int width, int height, long timestampNs) {
        GameRecorder.INSTANCE.onFrame(nv12, width, height, timestampNs);
    }
}

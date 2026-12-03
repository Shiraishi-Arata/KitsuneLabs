package com.arata.kitsunelabs.launcher.recorder;

import com.arata.kitsunelabs.launcher.bridge.NativeLibraryLoader;
import com.arata.kitsunelabs.launcher.vision.AIVisionService;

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

    private static boolean recorderEnabled = false;
    private static boolean visionEnabled = false;

    public static synchronized void setRecorderEnabled(boolean enabled) {
        recorderEnabled = enabled;
        updateCaptureState();
    }

    public static synchronized void setVisionEnabled(boolean enabled) {
        visionEnabled = enabled;
        updateCaptureState();
    }

    private static void updateCaptureState() {
        nativeSetRecording(recorderEnabled || visionEnabled);
    }

    /* 読み取り設定。maxDimension が 0 以下ならゲームの元サイズのまま。 */
    public static native boolean nativeConfigure(int maxDimension, int fps);

    /* フレーム取得のオンオフ。 */
    public static native void nativeSetRecording(boolean enabled);

    /* 0 なら OK。エラーコードは recorder_bridge.c を見ろ。 */
    public static native int nativeGetLastError();

    /* 直近フレームのサイズを「幅 << 16 | 高さ」で返す。 */
    public static native int nativeGetLastFrameSize();

    /* OpenAL の Oboe/AAudio 出力タップ。権限ダイアログは出さない。 */
    public static native void nativeAudioTapStart();

    public static native void nativeAudioTapStop();

    /** OpenAL タップを仕掛けられたら true。 */
    public static native boolean nativeAudioTapAvailable();

    /** ゲームが実際に OpenAL backend を開いたら true。 */
    public static native boolean nativeAudioTapBackendSeen();

    /**
     * PCM を読む。timing には取得時刻 ns、レート、チャンネル数を返す。
     * 時刻は enqueue 基準だから、読み出しが遅れても音が伸びない。
     */
    public static native int nativeAudioTapRead(byte[] dst, int length, long[] timing);

    /** 検出したストリームのサンプリングレート / チャンネル数。 */
    public static native int nativeAudioTapRate();

    public static native int nativeAudioTapChannels();

    /** リングバフから溢れて捨てたバイト数（診断用）。 */
    public static native long nativeAudioTapDropped();

    /* キューに積んだフレーム数。デバッグ用。 */
    public static native int nativeGetCapturedFrames();

    /** native（libpojavexec）から描画スレッドで呼ばれる。 */
    public static void onFrame(byte[] nv12, int width, int height, long timestampNs) {
        GameRecorder.INSTANCE.onFrame(nv12, width, height, timestampNs);
        AIVisionService.INSTANCE.onFrame(nv12, width, height, timestampNs);
    }
}

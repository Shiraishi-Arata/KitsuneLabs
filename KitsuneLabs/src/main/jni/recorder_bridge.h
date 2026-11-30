#ifndef KITSUNE_RECORDER_BRIDGE_H
#define KITSUNE_RECORDER_BRIDGE_H

/*
 * pojavSwapBuffers() から呼ぶやつ。バックバッファを出す直前に、ゲーム自身の
 * GL フレームバッファを Android 側のレコーダーへ渡す。録画中じゃなければ何もしない。
 *
 * わざと画面キャプチャじゃなくてレンダラ側で拾ってる。操作ボタンや IME、通知は
 * GL フレームバッファには入らないから絶対に映らない。アクティビティが非フォーカスでも
 * ゲームが描き続ける限り録画は続くってわけ。
 */
void recorder_maybe_capture(void);

/* 録画中はこれが 1 になる。レンダラはこれを見て、Surface が消えても
 * 元サイズの pbuffer を使い続ける（1x1 のダミーに落とさない）。 */
int recorder_wants_fullsize_pbuffer(void);

#endif /* KITSUNE_RECORDER_BRIDGE_H */

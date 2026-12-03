#ifndef KITSUNE_RECORDER_AUDIO_H
#define KITSUNE_RECORDER_AUDIO_H

/* bytehook_hook_single を渡す。libopenal 以外の音声は拾わない。 */
void recorder_audio_install_hooks(void *hook_single_fn);

#endif /* KITSUNE_RECORDER_AUDIO_H */

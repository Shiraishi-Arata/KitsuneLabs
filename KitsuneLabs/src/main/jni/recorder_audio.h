#ifndef KITSUNE_RECORDER_AUDIO_H
#define KITSUNE_RECORDER_AUDIO_H

/*
 * Installs the OpenAL output tap. Called from the existing bytehook
 * initialization (exit_hook.c) before libopenal.so is dlopened by Launcher.
 * hook_all_fn is bytehook_hook_all, passed as a function pointer so this
 * translation unit does not need to link bytehook itself.
 */
void recorder_audio_install_hooks(void *hook_all_fn);

#endif /* KITSUNE_RECORDER_AUDIO_H */

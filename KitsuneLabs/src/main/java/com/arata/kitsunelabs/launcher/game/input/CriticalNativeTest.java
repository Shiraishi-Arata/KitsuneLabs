package com.arata.kitsunelabs.launcher.game.input;

import androidx.annotation.Keep;
import dalvik.annotation.optimization.CriticalNative;

/**
 * <a href="https://github.com/PojavLauncherTeam/PojavLauncher/blob/v3_openjdk/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/CriticalNativeTest.java">From PojavLauncher</a>
 */
@Keep
public class CriticalNativeTest {
    @Keep
    @CriticalNative
    public static native void testCriticalNative(int arg0, int arg1);
    @Keep
    public static void invokeTest() {
        testCriticalNative(0, 0);
    }
}

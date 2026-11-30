package com.arata.kitsunelabs.launcher.utils.device

import com.arata.kitsunelabs.launcher.utils.device.Architecture.ARCH_ARM
import com.arata.kitsunelabs.launcher.utils.device.Architecture.ARCH_ARM64
import com.arata.kitsunelabs.launcher.utils.device.Architecture.ARCH_X86
import com.arata.kitsunelabs.launcher.utils.device.Architecture.ARCH_X86_64
import com.arata.kitsunelabs.launcher.utils.device.Architecture.UNSUPPORTED_ARCH
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import org.junit.Test

class ArchitectureTest {

    @Test
    fun testUniversalBuildAlwaysCompatible() {
        assertTrue(Architecture.isBuildArchCompatible("all", ARCH_ARM64))
        assertTrue(Architecture.isBuildArchCompatible("all", ARCH_ARM))
        assertTrue(Architecture.isBuildArchCompatible("all", ARCH_X86))
        assertTrue(Architecture.isBuildArchCompatible("all", ARCH_X86_64))
        assertTrue(Architecture.isBuildArchCompatible("all", UNSUPPORTED_ARCH))
    }

    @Test
    fun testMatchingArchitectures() {
        assertTrue(Architecture.isBuildArchCompatible("arm64", ARCH_ARM64))
        assertTrue(Architecture.isBuildArchCompatible("arm", ARCH_ARM))
        assertTrue(Architecture.isBuildArchCompatible("x86", ARCH_X86))
        assertTrue(Architecture.isBuildArchCompatible("x86_64", ARCH_X86_64))
    }

    @Test
    fun testMismatchedArchitectures() {
        //arm64 设备装 arm 包等跨架构场景
        assertFalse(Architecture.isBuildArchCompatible("arm64", ARCH_ARM))
        assertFalse(Architecture.isBuildArchCompatible("arm", ARCH_ARM64))
        assertFalse(Architecture.isBuildArchCompatible("x86", ARCH_X86_64))
        assertFalse(Architecture.isBuildArchCompatible("x86_64", ARCH_ARM64))
    }

    @Test
    fun testUnsupportedDeviceNeverMatches() {
        assertFalse(Architecture.isBuildArchCompatible("arm64", UNSUPPORTED_ARCH))
        assertFalse(Architecture.isBuildArchCompatible("arm", UNSUPPORTED_ARCH))
        assertFalse(Architecture.isBuildArchCompatible("x86", UNSUPPORTED_ARCH))
        assertFalse(Architecture.isBuildArchCompatible("x86_64", UNSUPPORTED_ARCH))
    }
}

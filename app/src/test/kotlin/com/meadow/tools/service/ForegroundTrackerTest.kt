package com.meadow.tools.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundTrackerTest {
    @Test
    fun homePackagesAreDetectedForDesktopPause() {
        val home = "com.example.launcher"
        ForegroundTracker.setHomePackages(setOf(home, "com.other.launcher"))
        assertTrue(ForegroundTracker.isHomePackage(home))
        assertFalse(ForegroundTracker.isHomePackage("com.example.exam"))
        assertFalse(ForegroundTracker.isHomePackage("com.meadow.tools"))
    }

    @Test
    fun recentCandidatesExcludeSelfSystemUiAndHome() {
        ForegroundTracker.clear()
        ForegroundTracker.setHomePackages(setOf("com.android.launcher"))
        ForegroundTracker.record("com.android.launcher")
        ForegroundTracker.record("com.android.systemui")
        ForegroundTracker.record("com.meadow.tools")
        ForegroundTracker.record("com.example.exam")
        assertEquals(listOf("com.example.exam"), ForegroundTracker.recentCandidates("com.meadow.tools"))
    }
}

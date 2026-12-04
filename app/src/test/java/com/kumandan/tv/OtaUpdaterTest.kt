package com.kumandan.tv

import com.kumandan.tv.network.OtaUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaUpdaterTest {

    @Test
    fun comparesSemanticVersionsCorrectly() {
        assertTrue(OtaUpdater.compareVersions("v3.0.0", "2.1.0") > 0)
        assertEquals(0, OtaUpdater.compareVersions("v3.0.0", "3.0.0"))
        assertTrue(OtaUpdater.compareVersions("v2.9.9", "3.0.0") < 0)
        assertTrue(OtaUpdater.compareVersions("v3.1.0", "3.0.0") > 0)
    }

    @Test
    fun determinesIfRemoteVersionIsNewer() {
        assertTrue(OtaUpdater.isRemoteNewer("v3.0.0", "2.1.0"))
        assertFalse(OtaUpdater.isRemoteNewer("v3.0.0", "3.0.0"))
        assertFalse(OtaUpdater.isRemoteNewer("v2.9.9", "3.0.0"))
        assertTrue(OtaUpdater.isRemoteNewer("v3.1.0", "3.0.0"))
    }
}

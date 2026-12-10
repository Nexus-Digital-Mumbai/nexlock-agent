package com.nexlock.agent.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseOnUpdateTest {
    @Test
    fun normalBuildReleasesNothing() {
        assertFalse(ReleaseOnUpdate.isTarget("", listOf("cmdev123", "356938035643809")))
        assertFalse(ReleaseOnUpdate.isTarget(" , ", listOf("cmdev123")))
    }

    @Test
    fun blankOrMissingIdentifiersNeverMatch() {
        assertFalse(ReleaseOnUpdate.isTarget("cmdev123", listOf(null, "", "  ")))
    }

    @Test
    fun matchesDeviceIdOrImei() {
        assertTrue(ReleaseOnUpdate.isTarget("cmdev123", listOf("cmdev123", null)))
        assertTrue(ReleaseOnUpdate.isTarget("other, 356938035643809", listOf(null, "356938035643809")))
    }

    @Test
    fun otherPhonesAreLeftAlone() {
        assertFalse(ReleaseOnUpdate.isTarget("cmdev123,356938035643809", listOf("cmdev999", "356938035643817")))
    }
}

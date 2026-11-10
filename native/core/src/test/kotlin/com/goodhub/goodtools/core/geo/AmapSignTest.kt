package com.goodhub.goodtools.core.geo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/geo_test.dart` `amapSign · 高德数字签名` 组（3 例）。 */
class AmapSignTest {

    @Test
    fun output32LowerHex() {
        val sig = amapSign(mapOf("key" to "K", "location" to "116.4,39.9"), "SECRET")
        assertEquals(32, sig.length)
        assertTrue(Regex("^[0-9a-f]{32}$").matches(sig))
    }

    @Test
    fun paramOrderIndependent() {
        val a = amapSign(mapOf("b" to "2", "a" to "1", "key" to "K"), "S")
        val b = amapSign(mapOf("key" to "K", "a" to "1", "b" to "2"), "S")
        assertEquals(a, b)
    }

    @Test
    fun deterministicAndSecretSensitive() {
        val p = mapOf("key" to "K", "q" to "x")
        assertEquals(amapSign(p, "S1"), amapSign(p, "S1"))
        assertNotEquals(amapSign(p, "S1"), amapSign(p, "S2"))
    }
}

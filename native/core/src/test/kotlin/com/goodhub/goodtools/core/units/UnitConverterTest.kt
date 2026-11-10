package com.goodhub.goodtools.core.units

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 移植自 `test/unit_converter_test.dart`（linear/affine/reciprocal/iecSi 四类 + 错误模型 + 注册表 + unit_list，23 例）。 */
class UnitConverterTest {

    // —— linear ——

    @Test
    fun linearKmHToMs() {
        val r = UnitConverter.convert(320.0, "km/h", "m/s")
        assertTrue(r.success)
        assertEquals(88.8889, r.value!!, 1e-4)
        assertEquals("km/h", r.fromUnit)
        assertEquals("m/s", r.toUnit)
        assertNotNull(r.formula)
    }

    @Test
    fun linearInToCm() {
        assertEquals(2.54, UnitConverter.convert(1.0, "in", "cm").value!!, 1e-9)
    }

    @Test
    fun linearChineseAlias() {
        assertEquals("km/h", UnitConverter.convert(100.0, "公里每小时", "m/s").fromUnit)
        assertEquals("km/h", UnitConverter.convert(100.0, "千米每小时", "m/s").fromUnit)
    }

    @Test
    fun linearMuAndJin() {
        assertEquals(666.6667, UnitConverter.convert(1.0, "亩", "m2").value!!, 1e-3)
        assertEquals(0.5, UnitConverter.convert(1.0, "斤", "kg").value!!, 1e-9)
    }

    // —— affine（温度）——

    @Test
    fun affineCtoF() {
        val r = UnitConverter.convert(100.0, "℃", "℉")
        assertTrue(r.success)
        assertEquals(212.0, r.value!!, 1e-6)
    }

    @Test
    fun affineFtoC() {
        assertEquals(100.0, UnitConverter.convert(212.0, "℉", "c").value!!, 1e-6)
    }

    @Test
    fun affineCK() {
        assertEquals(273.15, UnitConverter.convert(0.0, "c", "K").value!!, 1e-9)
        assertEquals(373.15, UnitConverter.convert(100.0, "c", "K").value!!, 1e-9)
    }

    // —— reciprocal（油耗/能效）——

    @Test
    fun reciprocalCrossLToMpg() {
        val r = UnitConverter.convert(8.0, "l/100km", "mpg")
        assertTrue(r.success)
        assertEquals(29.4019, r.value!!, 1e-3)
        assertTrue(r.formula!!.contains("235.215"))
    }

    @Test
    fun reciprocalCrossLToKmPerL() {
        assertEquals(12.5, UnitConverter.convert(8.0, "l/100km", "km/l").value!!, 1e-9)
    }

    @Test
    fun reciprocalSameMpgToKmPerL() {
        assertEquals(8.0 * 100.0 / 235.215, UnitConverter.convert(8.0, "mpg", "km/l").value!!, 1e-9)
    }

    @Test
    fun reciprocalZeroDivision() {
        val r = UnitConverter.convert(0.0, "l/100km", "mpg")
        assertFalse(r.success)
        assertEquals("DIVISION_BY_ZERO", r.code)
        assertNull(r.value)
    }

    // —— iec_si（存储 SI/IEC 显式区分）——

    @Test
    fun iecSiBytes() {
        assertEquals(1e6, UnitConverter.convert(1.0, "mb", "b").value!!, 1e-3)
        assertEquals(1048576.0, UnitConverter.convert(1.0, "mib", "b").value!!, 1e-3)
    }

    @Test
    fun iecSiMToMiB() {
        assertEquals(0.953674, UnitConverter.convert(1.0, "mb", "mib").value!!, 1e-6)
    }

    @Test
    fun iecSiKToKiB() {
        assertEquals(0.9765625, UnitConverter.convert(1.0, "kb", "kib").value!!, 1e-9)
    }

    // —— 错误模型 ——

    @Test
    fun errorDimensionMismatch() {
        val r = UnitConverter.convert(1.0, "m", "kg")
        assertFalse(r.success)
        assertEquals("DIMENSION_MISMATCH", r.code)
        val msg = r.message!!
        assertTrue(msg.contains("length"))
        assertTrue(msg.contains("mass"))
    }

    @Test
    fun errorUnknownUnitCandidates() {
        val r = UnitConverter.convert(1.0, "mphs", "km/h")
        assertFalse(r.success)
        assertEquals("UNKNOWN_UNIT", r.code)
        val cands = r.candidates!!
        assertTrue(cands.contains("mph"))
        assertFalse(cands.contains("s"))
    }

    @Test
    fun errorFullyUnknownNoCrash() {
        val r = UnitConverter.convert(1.0, "zzzz", "km/h")
        assertFalse(r.success)
        assertNotNull(r.candidates)
    }

    // —— 注册表 ——

    @Test
    fun registry11DimensionsWithBase() {
        assertEquals(11, UnitRegistry.dimensions.size)
        for (d in UnitRegistry.dimensions) {
            assertNotNull(UnitRegistry.baseOf(d), "量纲 $d 缺基准单位")
        }
        assertEquals("m/s", UnitRegistry.baseOf("speed")!!.id)
        assertEquals("b", UnitRegistry.baseOf("storage")!!.id)
        assertEquals("l/100km", UnitRegistry.baseOf("fuel_economy")!!.id)
    }

    @Test
    fun registryBareCIsCelsius() {
        assertEquals("c", UnitRegistry.find("c")!!.id)
        assertEquals("temperature", UnitRegistry.find("c")!!.dimension)
        assertEquals("lightspeed", UnitRegistry.find("lightspeed")!!.id)
    }

    @Test
    fun registrySymbolNormalize() {
        assertEquals("c", UnitRegistry.find("℃")!!.id)
        assertEquals("f", UnitRegistry.find("℉")!!.id)
        assertEquals("m2", UnitRegistry.find("m²")!!.id)
        assertEquals("ft2", UnitRegistry.find("sq ft")!!.id)
    }

    // —— 自省 unit_list ——

    @Test
    fun unitListDimensions() {
        val dims = UnitConverter.listDimensions()
        assertEquals(11, dims.size)
        assertEquals("area", dims.first()["dimension"])
        assertEquals("m2", dims.first()["baseUnit"])
    }

    @Test
    fun unitListByDimension() {
        val units = UnitConverter.listUnits(dimension = "speed")
        assertEquals(5, units.size)
        assertTrue(units.mapNotNull { it["id"] as? String }.containsAll(listOf("m/s", "km/h", "mph")))
        assertNotNull(units.first()["name"])
    }

    @Test
    fun unitListBySearch() {
        val units = UnitConverter.listUnits(dimension = "speed", search = "英里")
        assertEquals(1, units.size)
        assertEquals("mph", units.first()["id"])
    }
}

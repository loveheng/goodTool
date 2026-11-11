package com.goodhub.goodtools.core.units

/**
 * 单位注册表：11 量纲 × 4 transform 模型的**唯一真相源**
 * （`docs/product/calculator.md`「支持量纲与单位对照表」）。
 *
 * 移植自 `lib/tools/math/unit_registry.dart`。语言差异：Dart `/` 恒为浮点、
 * Kotlin `Int/Int` 是整除，故 `5/9`→`5.0/9.0`、`2000/3`→`2000.0/3.0`、整数 factor 补 `.0`。
 */
object UnitRegistry {

    /** 符号归一映射（calculator.md 显式列举的几类）。顺序不可调换（`sq ft` 须在去空白前替换）。 */
    private val charMap: Map<String, String> = linkedMapOf(
        "℃" to "celsius",
        "°c" to "celsius",
        "℉" to "fahrenheit",
        "°f" to "fahrenheit",
        "m²" to "m2",
        "m³" to "m3",
        "sq ft" to "ft2",
        "sqft" to "ft2",
    )

    private val units: List<UnitDefinition> = build()

    /** 归一化别名 → 单位定义（含 id 自身）。冲突即抛 fail-fast，禁静默覆盖。 */
    private val byAlias: Map<String, UnitDefinition> = buildAliasMap()

    /** 小写 + 去空白 + 符号归一；顺序不可调换（`sq ft` 须在去空白前替换）。 */
    fun normalizeUnitKey(raw: String): String {
        var s = raw.trim().lowercase()
        for ((k, v) in charMap) {
            s = s.replace(k, v)
        }
        return s.replace(Regex("\\s+"), "")
    }

    /** 查单位；未命中返回 null（调用方转 `UNKNOWN_UNIT` + candidates）。 */
    fun find(raw: String): UnitDefinition? = byAlias[normalizeUnitKey(raw)]

    /** 全部量纲名（升序，`unit_list` 无参时的一级目录）。 */
    val dimensions: List<String> = units.map { it.dimension }.distinct().sorted()

    /** 某量纲下的全部单位。 */
    fun unitsOf(dimension: String): List<UnitDefinition> = units.filter { it.dimension == dimension }

    /** 量纲的基准单位（显式登记，基准 id ≠ dimension 名）。 */
    private val baseUnitIds: Map<String, String> = mapOf(
        "length" to "m",
        "mass" to "kg",
        "time" to "s",
        "temperature" to "K",
        "area" to "m2",
        "volume" to "l",
        "speed" to "m/s",
        "storage" to "b",
        "pressure" to "pa",
        "power" to "w",
        "fuel_economy" to "l/100km",
    )

    fun baseOf(dimension: String): UnitDefinition? {
        val baseId = baseUnitIds[dimension] ?: return null
        return units.firstOrNull { it.dimension == dimension && it.id == baseId }
            ?: throw IllegalStateException("量纲 $dimension 登记的基准单位 $baseId 不在注册表中")
    }

    /** 全部单位（`unit_list` 不带 dimension 时的展开面）。 */
    val allUnits: List<UnitDefinition> = units

    /**
     * 近邻候选（`UNKNOWN_UNIT` 自愈用）：id/别名的包含与前缀匹配，最多 [limit] 个。
     * 防噪规则：① 单字符 id 不参与子串匹配；② 同分按 id 长度降序。
     */
    fun findSimilar(raw: String, limit: Int = 3): List<String> {
        val key = normalizeUnitKey(raw)
        if (key.isEmpty()) return emptyList()
        val scored = mutableListOf<Pair<String, Int>>()
        for (u in units) {
            val id = u.id.lowercase()
            if (id == key) continue
            var score = 0
            if (id.length >= 2 && key.length >= 2 && (id.contains(key) || key.contains(id))) {
                score = 2
            } else if (id.startsWith(key) || key.startsWith(id)) {
                score = 1
            } else if (u.aliases.any { a ->
                    val na = normalizeUnitKey(a)
                    na.length >= 2 && (na.contains(key) || key.contains(na))
                }) {
                score = 1
            }
            if (score > 0) scored.add(u.id to score)
        }
        scored.sortWith(compareByDescending<Pair<String, Int>> { it.second }.thenByDescending { it.first.length })
        return scored.take(limit).map { it.first }
    }

    private fun buildAliasMap(): Map<String, UnitDefinition> {
        val m = HashMap<String, UnitDefinition>()
        for (u in units) {
            val keys = listOf(normalizeUnitKey(u.id)) + u.aliases.map { normalizeUnitKey(it) }
            for (k in keys) {
                val existing = m[k]
                // 冲突 fail-fast：别名歧义必须在入库时暴露，禁静默覆盖（后写赢）。
                if (existing != null && existing.id != u.id) {
                    throw IllegalStateException(
                        "单位别名冲突: \"$k\" 同时归属 ${existing.id}(${existing.dimension}) 与 ${u.id}(${u.dimension})",
                    )
                }
                m[k] = u
            }
        }
        return m
    }

    private fun build(): List<UnitDefinition> = listOf(
        // ── length（基准 m）──────────────────────────────────────────
        UnitDefinition(id = "m", name = "米", dimension = "length",
            aliases = listOf("meter", "metre", "米"), symbols = listOf("m", "米")),
        UnitDefinition(id = "km", name = "千米", dimension = "length", factor = 1000.0,
            aliases = listOf("kilometer", "kilometre", "千米", "公里"), symbols = listOf("km", "千米", "公里")),
        UnitDefinition(id = "cm", name = "厘米", dimension = "length", factor = 0.01,
            aliases = listOf("centimeter", "厘米"), symbols = listOf("cm", "厘米")),
        UnitDefinition(id = "mm", name = "毫米", dimension = "length", factor = 0.001,
            aliases = listOf("millimeter", "毫米"), symbols = listOf("mm", "毫米")),
        UnitDefinition(id = "in", name = "英寸", dimension = "length", factor = 0.0254,
            aliases = listOf("inch", "inches", "英寸"), symbols = listOf("in", "英寸")),
        UnitDefinition(id = "ft", name = "英尺", dimension = "length", factor = 0.3048,
            aliases = listOf("foot", "feet", "英尺"), symbols = listOf("ft", "英尺")),
        UnitDefinition(id = "yd", name = "码", dimension = "length", factor = 0.9144,
            aliases = listOf("yard", "码"), symbols = listOf("yd", "码")),
        UnitDefinition(id = "mi", name = "英里", dimension = "length", factor = 1609.344,
            aliases = listOf("mile", "miles", "英里"), symbols = listOf("mi", "英里")),
        UnitDefinition(id = "nmi", name = "海里", dimension = "length", factor = 1852.0,
            aliases = listOf("nauticalmile", "海里"), symbols = listOf("nmi", "海里")),

        // ── mass（基准 kg）───────────────────────────────────────────
        UnitDefinition(id = "kg", name = "千克", dimension = "mass",
            aliases = listOf("kilogram", "千克", "公斤"), symbols = listOf("kg", "千克")),
        UnitDefinition(id = "g", name = "克", dimension = "mass", factor = 0.001,
            aliases = listOf("gram", "gramme", "克"), symbols = listOf("g", "克")),
        UnitDefinition(id = "mg", name = "毫克", dimension = "mass", factor = 1e-6,
            aliases = listOf("milligram", "毫克"), symbols = listOf("mg", "毫克")),
        UnitDefinition(id = "t", name = "吨", dimension = "mass", factor = 1000.0,
            aliases = listOf("ton", "tonne", "吨"), symbols = listOf("t", "吨")),
        UnitDefinition(id = "lb", name = "磅", dimension = "mass", factor = 0.45359237,
            aliases = listOf("pound", "pounds", "磅"), symbols = listOf("lb", "磅")),
        UnitDefinition(id = "oz", name = "盎司", dimension = "mass", factor = 0.028349523125,
            aliases = listOf("ounce", "盎司"), symbols = listOf("oz", "盎司")),
        UnitDefinition(id = "斤", name = "市斤", dimension = "mass", factor = 0.5,
            aliases = listOf("jin", "市斤"), symbols = listOf("斤", "市斤")),
        UnitDefinition(id = "两", name = "市两", dimension = "mass", factor = 0.05,
            aliases = listOf("liang"), symbols = listOf("两")),

        // ── time（基准 s）────────────────────────────────────────────
        UnitDefinition(id = "s", name = "秒", dimension = "time",
            aliases = listOf("sec", "second", "秒"), symbols = listOf("s", "秒")),
        UnitDefinition(id = "ms", name = "毫秒", dimension = "time", factor = 0.001,
            aliases = listOf("millisecond", "毫秒"), symbols = listOf("ms", "毫秒")),
        UnitDefinition(id = "min", name = "分钟", dimension = "time", factor = 60.0,
            aliases = listOf("minute", "分"), symbols = listOf("min", "分")),
        UnitDefinition(id = "h", name = "小时", dimension = "time", factor = 3600.0,
            aliases = listOf("hour", "hr", "小时", "时"), symbols = listOf("h", "小时")),
        UnitDefinition(id = "d", name = "天", dimension = "time", factor = 86400.0,
            aliases = listOf("day", "天", "日"), symbols = listOf("d", "天")),
        UnitDefinition(id = "wk", name = "周", dimension = "time", factor = 604800.0,
            aliases = listOf("week", "周", "星期"), symbols = listOf("wk", "周")),
        UnitDefinition(id = "yr", name = "年", dimension = "time", factor = 31536000.0,
            aliases = listOf("year", "年"), symbols = listOf("yr", "年")),

        // ── temperature（基准 K，仿射）──────────────────────────────
        UnitDefinition(id = "K", name = "开尔文", dimension = "temperature",
            transform = TransformType.affine, factor = 1.0, offset = 0.0,
            aliases = listOf("kelvin", "k", "开尔文"), symbols = listOf("K", "开尔文")),
        UnitDefinition(id = "c", name = "摄氏度", dimension = "temperature",
            transform = TransformType.affine, factor = 1.0, offset = 273.15,
            aliases = listOf("celsius", "centigrade", "摄氏度"), symbols = listOf("°C", "摄氏度")),
        UnitDefinition(id = "f", name = "华氏度", dimension = "temperature",
            transform = TransformType.affine,
            factor = 5.0 / 9.0,
            offset = 273.15 - 32.0 * 5.0 / 9.0,
            aliases = listOf("fahrenheit", "华氏度"), symbols = listOf("°F", "华氏度")),

        // ── area（基准 m2）──────────────────────────────────────────
        UnitDefinition(id = "m2", name = "平方米", dimension = "area",
            aliases = listOf("squaremeter", "平方米"), symbols = listOf("m²", "平方米")),
        UnitDefinition(id = "km2", name = "平方千米", dimension = "area",
            factor = 1e6, aliases = listOf("squarekilometer", "平方千米"), symbols = listOf("km²", "平方千米")),
        UnitDefinition(id = "cm2", name = "平方厘米", dimension = "area",
            factor = 1e-4, aliases = listOf("squarecentimeter", "平方厘米"), symbols = listOf("cm²", "平方厘米")),
        UnitDefinition(id = "ft2", name = "平方英尺", dimension = "area",
            factor = 0.09290304, aliases = listOf("squarefoot", "平方英尺"), symbols = listOf("ft²", "平方英尺")),
        UnitDefinition(id = "ha", name = "公顷", dimension = "area", factor = 10000.0,
            aliases = listOf("hectare", "公顷"), symbols = listOf("ha", "公顷")),
        UnitDefinition(id = "acre", name = "英亩", dimension = "area",
            factor = 4046.8564224, aliases = listOf("英亩"), symbols = listOf("acre", "英亩")),
        UnitDefinition(id = "亩", name = "亩", dimension = "area",
            factor = 2000.0 / 3.0, aliases = listOf("mu"), symbols = listOf("亩")),

        // ── volume（基准 l）─────────────────────────────────────────
        UnitDefinition(id = "l", name = "升", dimension = "volume",
            aliases = listOf("liter", "litre", "升"), symbols = listOf("L", "升")),
        UnitDefinition(id = "ml", name = "毫升", dimension = "volume", factor = 0.001,
            aliases = listOf("milliliter", "毫升"), symbols = listOf("mL", "毫升")),
        UnitDefinition(id = "m3", name = "立方米", dimension = "volume", factor = 1000.0,
            aliases = listOf("cubicmeter", "立方米"), symbols = listOf("m³", "立方米")),
        UnitDefinition(id = "gal", name = "美制加仑", dimension = "volume",
            factor = 3.785411784, aliases = listOf("galus", "gallon", "加仑"), symbols = listOf("gal", "加仑")),
        UnitDefinition(id = "gal_uk", name = "英制加仑", dimension = "volume",
            factor = 4.54609, aliases = listOf("galuk", "imperialgallon", "英加仑"), symbols = listOf("gal(UK)", "英加仑")),
        UnitDefinition(id = "fl_oz", name = "美制液量盎司", dimension = "volume",
            factor = 0.0295735295625, aliases = listOf("fluidounce", "液量盎司"), symbols = listOf("fl oz", "液量盎司")),

        // ── speed（基准 m/s）────────────────────────────────────────
        UnitDefinition(id = "m/s", name = "米每秒", dimension = "speed",
            aliases = listOf("mps", "meterspersecond", "米每秒"), symbols = listOf("m/s", "米每秒")),
        UnitDefinition(id = "km/h", name = "千米每小时", dimension = "speed",
            factor = 1.0 / 3.6,
            aliases = listOf("kph", "kmh", "kilometersperhour", "千米每小时", "公里每小时"),
            symbols = listOf("km/h", "千米每小时")),
        UnitDefinition(id = "mph", name = "英里每小时", dimension = "speed",
            factor = 0.44704, aliases = listOf("milesperhour", "英里每小时"), symbols = listOf("mph", "英里每小时")),
        UnitDefinition(id = "knot", name = "节", dimension = "speed",
            factor = 0.514444444444444, aliases = listOf("kn", "kt", "节"), symbols = listOf("knot", "节")),
        // 注：裸 `c` 归属 temperature 的摄氏度（真实歧义）。光速以 `lightspeed` 为 id、
        // `c` 仅作展示符号、**不入别名表**。
        UnitDefinition(id = "lightspeed", name = "光速", dimension = "speed",
            factor = 299792458.0, aliases = listOf("光速"), symbols = listOf("c", "光速")),

        // ── storage（基准 byte，SI / IEC 显式区分）───────────────────
        UnitDefinition(id = "b", name = "字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1.0,
            aliases = listOf("byte", "bytes", "字节"), symbols = listOf("B", "字节")),
        UnitDefinition(id = "kb", name = "千字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1e3,
            aliases = listOf("kilobyte", "千字节"), symbols = listOf("kB", "千字节")),
        UnitDefinition(id = "mb", name = "兆字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1e6,
            aliases = listOf("megabyte", "兆字节"), symbols = listOf("MB", "兆字节")),
        UnitDefinition(id = "gb", name = "吉字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1e9,
            aliases = listOf("gigabyte", "吉字节"), symbols = listOf("GB", "吉字节")),
        UnitDefinition(id = "tb", name = "太字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1e12,
            aliases = listOf("terabyte", "太字节"), symbols = listOf("TB", "太字节")),
        UnitDefinition(id = "kib", name = "二进制千字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1024.0,
            aliases = listOf("kibibyte", "二进制千字节"), symbols = listOf("KiB")),
        UnitDefinition(id = "mib", name = "二进制兆字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1048576.0,
            aliases = listOf("mebibyte", "二进制兆字节"), symbols = listOf("MiB")),
        UnitDefinition(id = "gib", name = "二进制吉字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1073741824.0,
            aliases = listOf("gibibyte", "二进制吉字节"), symbols = listOf("GiB")),
        UnitDefinition(id = "tib", name = "二进制太字节", dimension = "storage",
            transform = TransformType.iecSi, factor = 1099511627776.0,
            aliases = listOf("tebibyte", "二进制太字节"), symbols = listOf("TiB")),

        // ── pressure（基准 pa）──────────────────────────────────────
        UnitDefinition(id = "pa", name = "帕斯卡", dimension = "pressure",
            aliases = listOf("pascal", "帕斯卡", "帕"), symbols = listOf("Pa", "帕斯卡")),
        UnitDefinition(id = "kpa", name = "千帕", dimension = "pressure",
            factor = 1000.0, aliases = listOf("kilopascal", "千帕"), symbols = listOf("kPa", "千帕")),
        UnitDefinition(id = "mpa", name = "兆帕", dimension = "pressure",
            factor = 1e6, aliases = listOf("megapascal", "兆帕"), symbols = listOf("MPa", "兆帕")),
        UnitDefinition(id = "bar", name = "巴", dimension = "pressure", factor = 1e5,
            aliases = listOf("巴"), symbols = listOf("bar", "巴")),
        UnitDefinition(id = "psi", name = "磅力每平方英寸", dimension = "pressure",
            factor = 6894.757293168, aliases = listOf("磅力每平方英寸"), symbols = listOf("psi")),
        UnitDefinition(id = "atm", name = "标准大气压", dimension = "pressure",
            factor = 101325.0, aliases = listOf("atmosphere", "标准大气压"), symbols = listOf("atm", "标准大气压")),
        UnitDefinition(id = "mmhg", name = "毫米汞柱", dimension = "pressure",
            factor = 133.322387415, aliases = listOf("毫米汞柱"), symbols = listOf("mmHg")),

        // ── power（基准 w）──────────────────────────────────────────
        UnitDefinition(id = "w", name = "瓦", dimension = "power",
            aliases = listOf("watt", "瓦"), symbols = listOf("W", "瓦")),
        UnitDefinition(id = "kw", name = "千瓦", dimension = "power", factor = 1000.0,
            aliases = listOf("kilowatt", "千瓦"), symbols = listOf("kW", "千瓦")),
        UnitDefinition(id = "mw", name = "兆瓦", dimension = "power", factor = 1e6,
            aliases = listOf("megawatt", "兆瓦"), symbols = listOf("MW", "兆瓦")),
        UnitDefinition(id = "hp", name = "马力", dimension = "power",
            factor = 735.49875, aliases = listOf("horsepower", "公制马力", "马力"), symbols = listOf("hp", "马力")),

        // ── fuel_economy（基准 l/100km，反比例）─────────────────────
        UnitDefinition(id = "l/100km", name = "升每百公里", dimension = "fuel_economy",
            transform = TransformType.reciprocal, reciprocalK = 1.0,
            aliases = listOf("lper100km", "升每百公里"), symbols = listOf("L/100km")),
        UnitDefinition(id = "km/l", name = "千米每升", dimension = "fuel_economy",
            transform = TransformType.reciprocal, reciprocalK = 100.0,
            aliases = listOf("kmperl", "千米每升", "公里每升"), symbols = listOf("km/L")),
        UnitDefinition(id = "mpg", name = "英里每加仑", dimension = "fuel_economy",
            transform = TransformType.reciprocal, reciprocalK = 235.215,
            aliases = listOf("mpgus", "milespergallon", "英里每加仑"), symbols = listOf("mpg", "英里每加仑")),
        UnitDefinition(id = "mpg_uk", name = "英里每英加仑", dimension = "fuel_economy",
            transform = TransformType.reciprocal, reciprocalK = 282.48,
            aliases = listOf("milespergallonuk", "英里每英加仑"), symbols = listOf("mpg(UK)")),
    )
}

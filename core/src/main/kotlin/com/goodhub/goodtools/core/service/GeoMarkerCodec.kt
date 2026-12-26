// 地图标记导入导出编解码（trip-plan S3，docs/project/trip-plan.md §3.3）。
// 坐标边界口径：内部存储 GCJ-02 单一不变；GPX 按国际规范以 WGS-84 写出/读入
//（边界经 CoordConvert 离线转换，外部工具不偏移）；JSON 自带 coordSys 显式字段。
// 解析 fail-closed：整体结构坏 → FORMAT_INVALID / EMPTY_FILE；单条坏 → 跳过并入错误清单。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.CoordSystem
import com.goodhub.goodtools.core.geo.GeoPoint
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException

/** 导入条目（已转换到 GCJ-02 入库口径）。 */
data class ImportedMarker(
    val name: String,
    val lat: Double,
    val lng: Double,
    val category: MarkerCategory,
    val note: String?,
    /** JSON 全量保真来源的分组名；null = 落目标组/未分组。 */
    val groupName: String?,
    /** 访问状态（差异化②a）；GPX 无此概念默认 false。 */
    val visited: Boolean = false,
    /** 星级（geo S1）；非标格式缺省 null。 */
    val rating: Int? = null,
)

/** 单条跳过原因（结果清单展示给用户）。 */
data class ImportSkipped(val index: Int, val name: String, val reason: String)

/** 导入解析结果：有效条目 + 跳过清单。 */
data class ImportParseResult(val entries: List<ImportedMarker>, val skipped: List<ImportSkipped>)

/** 导入 JSON 中间形状（Gson 反序列化载体；缺字段可空防御）。 */
private data class ImportMarkerPayload(
    val name: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val category: String? = null,
    val note: String? = null,
    val groupName: String? = null,
    /** 导出侧分组 id；导入经 groups 数组映射回组名（跨设备组 id 无意义）。 */
    val groupId: String? = null,
    /** 访问状态（差异化②a）；缺省 false = 想去。 */
    val visited: Boolean? = null,
    /** 星级（geo S1）；缺省 null = 未评。 */
    val rating: Int? = null,
)

private data class ImportJsonPayload(
    val coordSys: String? = null,
    val markers: List<ImportMarkerPayload>? = null,
    val groups: List<ImportGroupPayload>? = null,
)

private data class ImportGroupPayload(val id: String? = null, val name: String? = null)

/** 导出 JSON：全量保真（分组一并带出；coordSys 显式声明防歧义）。 */
fun exportMarkersJson(markers: List<GeoMarker>, groups: List<MarkerGroup>): String {
    val payload = linkedMapOf(
        "coordSys" to "GCJ-02",
        "groups" to groups.map { linkedMapOf("id" to it.id, "name" to it.name) },
        "markers" to markers.map {
            linkedMapOf<String, Any?>(
                "name" to it.name,
                "lat" to it.lat,
                "lng" to it.lng,
                "category" to it.category.name,
                "note" to it.note,
                "groupId" to it.groupId,
                "visited" to it.visited,
                "rating" to it.rating,
            )
        },
    )
    return Gson().toJson(payload)
}

/** 导出 GeoJSON（geo S1）：RFC 7946 FeatureCollection——坐标强制 [lng, lat] 序且为 WGS-84；
 *  扩展字段（rating/visited）走 properties（外部标准工具容忍未知键）；分组不导出（无归属语义）。 */
fun exportMarkersGeoJson(markers: List<GeoMarker>): String {
    val features = markers.map { m ->
        val wgs = CoordConvert.gcj02ToWgs84(GeoPoint(m.lat, m.lng))
        linkedMapOf<String, Any?>(
            "type" to "Feature",
            "geometry" to linkedMapOf(
                "type" to "Point",
                "coordinates" to listOf("%.6f".format(wgs.lng).toDouble(), "%.6f".format(wgs.lat).toDouble()),
            ),
            "properties" to linkedMapOf<String, Any?>(
                "name" to m.name,
                "category" to m.category.name,
                "note" to m.note,
                "visited" to m.visited,
                "rating" to m.rating,
            ),
        )
    }
    return Gson().toJson(
        linkedMapOf(
            "type" to "FeatureCollection",
            "features" to features,
        ),
    )
}

/** 导出 GPX：GCJ-02 → WGS-84 边界转换（GPX 规范强制 WGS-84，直出会偏 300–700 米）。 */
fun exportMarkersGpx(markers: List<GeoMarker>): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<gpx version=\"1.1\" creator=\"goodTools\">\n")
    for (m in markers) {
        val wgs = CoordConvert.gcj02ToWgs84(GeoPoint(m.lat, m.lng))
        sb.append("<wpt lat=\"%.6f\" lon=\"%.6f\">".format(wgs.lat, wgs.lng)).append('\n')
        sb.append("<name>").append(m.name.xmlEscaped()).append("</name>\n")
        m.note?.let { sb.append("<desc>").append(it.xmlEscaped()).append("</desc>\n") }
        m.rating?.let { sb.append("<rating>").append(it).append("</rating>\n") }
        sb.append("</wpt>\n")
    }
    sb.append("</gpx>\n")
    return sb.toString()
}

/** 导入 JSON：结构坏抛 [MarkerImportFormatException]；逐条校验跳过坏条目。 */
fun importMarkersJson(content: String): ImportParseResult {
    val payload = try {
        Gson().fromJson(content, ImportJsonPayload::class.java)
    } catch (e: JsonSyntaxException) {
        throw MarkerImportFormatException("JSON 结构不可解析：${e.message}")
    }
    val markers = payload?.markers
        ?: throw MarkerImportFormatException("缺少 markers 数组")
    if (payload.coordSys != null && payload.coordSys.uppercase() != "GCJ-02") {
        throw MarkerImportFormatException("不支持的 coordSys：${payload.coordSys}（仅 GCJ-02）")
    }
    val out = mutableListOf<ImportedMarker>()
    val skipped = mutableListOf<ImportSkipped>()
    // 分组 id → 名映射：导出侧条目带 groupId，导入按 groups 数组还原组名（跨设备组 id 无意义）。
    val groupNames = payload.groups
        ?.mapNotNull { g -> g?.id?.let { id -> id to (g.name ?: "") } }
        ?.toMap()
        ?.filterValues { it.isNotBlank() }
        ?: emptyMap()
    for ((idx, m) in markers.withIndex()) {
        val name = m?.name?.trim().orEmpty()
        val lat = m?.lat
        val lng = m?.lng
        when {
            name.isEmpty() -> skipped.add(ImportSkipped(idx, name, "缺少名称"))
            lat == null || lng == null -> skipped.add(ImportSkipped(idx, name, "缺少经纬度"))
            lat < -90 || lat > 90 || lng < -180 || lng > 180 ->
                skipped.add(ImportSkipped(idx, name, "坐标越界（lat=$lat, lng=$lng）"))
            else -> {
                val groupName = m?.groupName?.trim()?.ifEmpty { null }
                    ?: m?.groupId?.let { id -> groupNames[id] }?.ifEmpty { null }
                out.add(
                    ImportedMarker(
                        name = name,
                        lat = lat,
                        lng = lng,
                        category = MarkerCategory.parse(m?.category ?: "OTHER") ?: MarkerCategory.OTHER,
                        note = m?.note,
                        groupName = groupName,
                        visited = m?.visited ?: false,
                        rating = m?.rating?.takeIf { r -> r in 1..5 },
                    ),
                )
            }
        }
    }
    return ImportParseResult(out, skipped)
}

/** 导入 GPX：WGS-84 → GCJ-02 边界转换；结构坏抛 [MarkerImportFormatException]。 */
fun importMarkersGpx(content: String): ImportParseResult {
    val out = mutableListOf<ImportedMarker>()
    val skipped = mutableListOf<ImportSkipped>()
    val wpts = GPX_WPT_REGEX.findAll(content).toList()
    if (wpts.isEmpty()) {
        // 结构合法（含 gpx 根标签）但零航点 = 空文件语义（上层转 EMPTY_FILE）；
        // 连 gpx 结构都没有 = 结构不可解析（FORMAT_INVALID）。
        if (!content.contains("<gpx")) {
            throw MarkerImportFormatException("未找到任何 <wpt> 航点（非 GPX 内容）")
        }
        return ImportParseResult(emptyList(), emptyList())
    }
    for ((idx, match) in wpts.withIndex()) {
        val body = match.value
        val lat = body.regexAttr("lat")
        val lng = body.regexAttr("lon")
        val name = body.regexAttr("name", bodyOnly = true)
        val note = body.regexAttr("desc", bodyOnly = true)
        val rating = body.regexAttr("rating", bodyOnly = true)?.trim()?.toIntOrNull()?.takeIf { it in 1..5 }
        val latV = lat?.trim()?.toDoubleOrNull()
        val lngV = lng?.trim()?.toDoubleOrNull()
        val displayName = name?.trim().takeUnless { it.isNullOrEmpty() } ?: "导入点 ${idx + 1}"
        when {
            latV == null || lngV == null -> skipped.add(ImportSkipped(idx, displayName, "经纬度缺失或非法"))
            latV < -90 || latV > 90 || lngV < -180 || lngV > 180 ->
                skipped.add(ImportSkipped(idx, displayName, "坐标越界（lat=$latV, lng=$lngV）"))
            else -> {
                // WGS-84 → GCJ-02 边界转换（入库口径）。
                val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(latV, lngV))
                out.add(
                    ImportedMarker(
                        name = displayName,
                        lat = gcj.lat,
                        lng = gcj.lng,
                        category = MarkerCategory.OTHER,
                        note = note?.trim()?.ifEmpty { null },
                        groupName = null,
                        rating = rating,
                    ),
                )
            }
        }
    }
    return ImportParseResult(out, skipped)
}

/** 导入格式门禁机器码（doc 契约 = docs/project/trip-plan.md §3.3）。 */
class MarkerImportFormatException(message: String) : Exception(message)

/** 导出 KML：GCJ-02 → WGS-84（KML 规范同 GPX 强制 WGS-84）；coordinates 为 lng,lat 序。 */
fun exportMarkersKml(markers: List<GeoMarker>): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>\n")
    for (m in markers) {
        val wgs = CoordConvert.gcj02ToWgs84(GeoPoint(m.lat, m.lng))
        sb.append("<Placemark>\n")
        sb.append("<name>").append(m.name.xmlEscaped()).append("</name>\n")
        m.note?.let { sb.append("<description>").append(it.xmlEscaped()).append("</description>\n") }
        m.rating?.let {
            sb.append("<ExtendedData><rating>").append(it).append("</rating></ExtendedData>\n")
        }
        sb.append("<Point><coordinates>")
        sb.append("%.6f,%.6f".format(wgs.lng, wgs.lat))
        sb.append("</coordinates></Point>\n")
        sb.append("</Placemark>\n")
    }
    sb.append("</Document></kml>\n")
    return sb.toString()
}

/** 导入 KML：WGS-84 → GCJ-02 边界转换（coordinates 为 lng,lat 序）；逐条校验同 GPX 口径。 */
fun importMarkersKml(content: String): ImportParseResult {
    val out = mutableListOf<ImportedMarker>()
    val skipped = mutableListOf<ImportSkipped>()
    val placemarks = KML_PLACEMARK_REGEX.findAll(content).toList()
    if (placemarks.isEmpty()) {
        if (!content.contains("<kml")) {
            throw MarkerImportFormatException("未找到任何 <Placemark>（非 KML 内容）")
        }
        return ImportParseResult(emptyList(), emptyList())
    }
    for ((idx, match) in placemarks.withIndex()) {
        val body = match.value
        val name = body.regexAttr("name", bodyOnly = true)?.trim().takeUnless { it.isNullOrEmpty() } ?: "导入点 ${idx + 1}"
        val note = body.regexAttr("description", bodyOnly = true)?.trim()?.ifEmpty { null }
        val rating = body.regexAttr("rating", bodyOnly = true)?.trim()?.toIntOrNull()?.takeIf { it in 1..5 }
        val coords = KML_COORDS_REGEX.find(body)?.groupValues?.get(1)?.trim()
        val parts = coords?.split(",") ?: emptyList()
        val lngV = parts.getOrNull(0)?.toDoubleOrNull()
        val latV = parts.getOrNull(1)?.toDoubleOrNull()
        when {
            latV == null || lngV == null -> skipped.add(ImportSkipped(idx, name, "coordinates 缺失或非法"))
            latV < -90 || latV > 90 || lngV < -180 || lngV > 180 ->
                skipped.add(ImportSkipped(idx, name, "坐标越界（lat=$latV, lng=$lngV）"))
            else -> {
                val gcj = CoordConvert.wgs84ToGcj02(GeoPoint(latV, lngV))
                out.add(
                    ImportedMarker(
                        name = name,
                        lat = gcj.lat,
                        lng = gcj.lng,
                        category = MarkerCategory.OTHER,
                        note = note,
                        groupName = null,
                        rating = rating,
                    ),
                )
            }
        }
    }
    return ImportParseResult(out, skipped)
}

private val GPX_WPT_REGEX = Regex("<wpt\\b[^>]*>.*?</wpt>", RegexOption.DOT_MATCHES_ALL)

private val KML_PLACEMARK_REGEX = Regex("<Placemark>.*?</Placemark>", RegexOption.DOT_MATCHES_ALL)

private val KML_COORDS_REGEX = Regex("<coordinates>(.*?)</coordinates>", RegexOption.DOT_MATCHES_ALL)

private fun String.xmlEscaped(): String =
    replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** <wpt lat= lon=> 属性读取；bodyOnly=true 时取同名元素文本。 */
private fun String.regexAttr(attr: String, bodyOnly: Boolean = false): String? {
    if (!bodyOnly) {
        val m = Regex("$attr\\s*=\\s*\"([^\"]*)\"").find(this) ?: return null
        return m.groupValues[1]
    }
    val m = Regex("<$attr[^>]*>(.*?)</$attr>", RegexOption.DOT_MATCHES_ALL).find(this) ?: return null
    return m.groupValues[1].replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

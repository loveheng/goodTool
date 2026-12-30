// geo 领域网关适配层（S4，移植自 lib/tools/geo_tool.dart）：把 lib/geo 纯内核
// + 注入端口包成 1 个 MCP 工具，注册 product/geo.md 定义的 9 个原子动作——
// action 名原样沿用能力文档，不改名、不自造（G1）。
//
// 可见性（§3.3 G2）：仅公开 buildGeoTool()；具体子操作类为 internal。
// 依赖性（无头红线）：geo.md「档位：均为 R」⇒ 全 R 档 —— 本文件不 import
// CommandGateway、不出现 dispatch / admits 调用；所有 IO 经 LocationSensorProvider
// / GeoHttpProvider 注入。
// GeoHttpProvider 内部 key 由实现从设置注入；唯 v3/staticmap 需拼 URL 而非发 JSON 请求，
// 故 web key/secret 以**静态配置**随 buildGeoTool 注入（不给 LLM 露出 key 入参）。
//
// **JVM 同步化**（模块 #6/#7 同一裁决）：reader 为同步 `() -> String?`。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.geo.AmapStaticMap
import com.goodhub.goodtools.core.geo.CoordConvert
import com.goodhub.goodtools.core.geo.CoordSystem
import com.goodhub.goodtools.core.geo.GeoPoint
import com.goodhub.goodtools.core.geo.LatLngBounds
import com.goodhub.goodtools.core.geo.MarkerSize
import com.goodhub.goodtools.core.geo.StaticMapMarker
import com.goodhub.goodtools.core.geo.StaticMapPath
import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.GeoHttpProvider
import com.goodhub.goodtools.core.mcp.GeoHttpException
import com.goodhub.goodtools.core.mcp.LocationSensorProvider
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.ToolVisibility
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseDouble
import com.goodhub.goodtools.core.mcp.parseInt
import com.goodhub.goodtools.core.mcp.parseBool

/** 合法的路径规划模式（高德四模态，超出即 INVALID_ARGUMENT，不静默兜底 driving）。 */
private val ROUTE_MODES = setOf("driving", "walking", "bicycling", "transit")

/** 公开入口：构建 `geo` 领域网关，注册 9 个子操作。
 *
 * 全部 R 档（geo.md 档位表均为 R），commandGateway 传 null——call 仅 W 档才触达
 * 网关，R 档物理不可穿透（fail-closed）。
 *
 * [sensor] 设备定位/磁力计端口；[http] 高德 Web 服务端口（含 IP 定位兜底）；
 * [webKeyReader]/[secretReader] 静态图 URL 拼装所需配置（成像签名用，无则不出图）——
 * **同步构造器 + 懒读**：装配面是同步的，而 KV 读配置在请求时发生；副作用是用户在
 * 设置里补填 Key 后**无需重建工具面**即生效（与 AmapHttpProvider 同范式）。
 * 两个 reader 缺省（null）⇒ 静态图返回 `ERR_AMAP_KEY_MISSING`（fail-closed）。
 *
 * [ToolVisibility.SHARED]：本域属四大聚合工具之一，声明允许宿主收进共享面。
 */
fun buildGeoTool(
    sensor: LocationSensorProvider,
    http: GeoHttpProvider,
    webKeyReader: (() -> String?)? = null,
    secretReader: (() -> String?)? = null,
    /** 写门禁网关（trip-plan S1）：注入后启用 marker/group W 档子操作；null = 纯 R 档。 */
    writeGateway: com.goodhub.goodtools.core.action.CommandGateway? = null,
    markerStore: com.goodhub.goodtools.core.service.GeoMarkerStore? = null,
    /** 轨迹 Actor（geo S2）：注入后启用 track_* 8 子操作；null = 不挂载。 */
    trackActors: com.goodhub.goodtools.core.service.GeoTrackActors? = null,
): CategoryTool {
    val cat = CategoryTool(
        categoryName = "geo",
        categoryDescription = "地理与地图：当前定位（GPS 优先，无权限回退 IP 定位）/ 正逆地理编码 / POI 检索" +
            "（城市关键字 + 周边检索）/ 多模态路径规划 / 静态图 / 指南针 / 测距 / 地图标记管理。" +
            "入参坐标可用 coordSystem 声明 WGS84|GCJ02（GPS 原生默认 WGS84），内核在调用高德前统一归一化到 GCJ-02。",
        commandGateway = writeGateway,
        visibility = ToolVisibility.SHARED,
        // SDK 0.2.0 annotations：未注入标记 store 时全只读；注入后 marker/group CRUD
        // 为 W 档混合域——destructiveHint 替代 readOnlyHint（对齐 system_pim 口径）。
        readOnlyHint = markerStore == null,
        destructiveHint = markerStore != null,
    )
    cat.register(GeoCurrentSub(sensor, http))
    cat.register(GeoIpLocateSub(http))
    cat.register(GeoCompassSub(sensor))
    cat.register(GeoDistanceSub(http))
    cat.register(GeoGeocodeSub(http))
    cat.register(GeoReverseSub(http))
    cat.register(GeoSearchPoiSub(http))
    cat.register(GeoRouteSub(http))
    cat.register(GeoStaticMapSub(webKeyReader, secretReader))
    if (markerStore != null && writeGateway != null) {
        // trip-plan S1：标记读直连 store（R），CRUD 走网关（W，校验下沉 GeoMarkerActors）。
        cat.register(GeoMarkerListSub(markerStore))
        cat.register(MarkerAddSub())
        cat.register(MarkerUpdateSub())
        cat.register(MarkerDeleteSub())
        cat.register(GroupAddSub())
        cat.register(GroupUpdateSub())
        cat.register(GroupDeleteSub())
        // geo S1：本地检索（search 全文子串 / near 距离排序），纯本地算不依赖网络。
        cat.register(GeoMarkerSearchSub(markerStore))
        cat.register(GeoMarkerNearSub(markerStore))
        // geo S2：轨迹录制 8 action（trackActors 注入即注册；未注入 = 无轨迹能力）。
        trackActors?.let { a ->
            cat.register(TrackStartSub(a))
            cat.register(TrackStopSub(a))
            cat.register(TrackPauseSub(a))
            cat.register(TrackResumeSub(a))
            cat.register(TrackDeleteSub(a))
            cat.register(GeoTrackListSub(a))
            cat.register(GeoTrackGetSub(a))
            cat.register(GeoTrackExportSub(a))
        }
    }
    return cat
}

// ---------------------------------------------------------------------------
// 出参与错误口径：err / jsonSuccess 复用 MathTool.kt 的包级实现
// ---------------------------------------------------------------------------

// ---------------------------------------------------------------------------
// 入参宽容解析（G5）：不可解析一律返回 null → 转带 code 的 error，**禁取默认值兜底**
// ---------------------------------------------------------------------------

/** 数值（高德偶以字符串形式返回 duration/distance）。 */
private fun num(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull()
    else -> null
}

/** `{lat, lng}` 对象 → 坐标点。 */
private fun parsePoint(val0: Any?): GeoPoint? {
    if (val0 !is Map<*, *>) return null
    val lat = parseDouble(val0["lat"])
    val lng = parseDouble(val0["lng"])
    if (lat == null || lng == null) return null
    return GeoPoint(lat, lng)
}

/** 坐标系名 → 枚举；GPS 原生（设备/LLM 常见）默认 WGS-84。 */
private fun systemOf(val0: Any?): CoordSystem {
    val s = (val0 as? String)?.trim()?.uppercase() ?: ""
    return when (s) {
        "GCJ02" -> CoordSystem.GCJ02
        "BD09" -> CoordSystem.BD09
        else -> CoordSystem.WGS84
    }
}

private fun nameOf(s: CoordSystem): String = when (s) {
    CoordSystem.WGS84 -> "WGS84"
    CoordSystem.GCJ02 -> "GCJ02"
    CoordSystem.BD09 -> "BD09"
}

/** 高德 location 串 `"lng,lat"` → 坐标点。 */
private fun parseLocationString(val0: Any?): GeoPoint? {
    if (val0 !is String) return null
    val parts = val0.split(",")
    if (parts.size < 2) return null
    val lng = parts[0].toDoubleOrNull()
    val lat = parts[1].toDoubleOrNull()
    if (lng == null || lat == null) return null
    return GeoPoint(lat, lng)
}

/** 坐标 → 高德 `location`/`origin`/`destination` 查询串（统一 `lng,lat`）。 */
private fun locQuery(p: GeoPoint): String =
    "${"%.6f".format(p.lng)},${"%.6f".format(p.lat)}"

// ---------------------------------------------------------------------------
// 高德 REST 统一调用：异常/失败状态/结构漂移 → 带 code 的 error（不吞、不上抛）
// ---------------------------------------------------------------------------

private fun amapGet(
    http: GeoHttpProvider,
    path: String,
    query: Map<String, String>,
    parse: (Map<String, Any?>) -> Map<String, Any?>,
): SubActionResult {
    val body: Map<String, Any?> = try {
        http.get(path, query)
    } catch (e: GeoHttpException) {
        // ERR_AMAP_KEY_MISSING / ERR_AMAP_API：机器码透出，引导 UI 弹配置卡（不闪退）。
        return err(e.code, e.message ?: "")
    } catch (e: Exception) {
        return err("AMAP_HTTP_ERROR", e.toString())
    }

    val status = body["status"]
    if (status != null && status.toString() != "1") {
        val info = body["info"]?.toString() ?: "高德 Web 服务返回失败状态"
        val infocode = body["infocode"]?.toString()
        return err(
            if (!infocode.isNullOrEmpty()) infocode else "AMAP_API_ERROR",
            info,
        )
    }

    val payload: Map<String, Any?> = try {
        parse(body)
    } catch (e: ParseException) {
        return err("AMAP_PARSE_ERROR", "高德响应结构不符合预期：${e.message}")
    }
    return jsonSuccess(LinkedHashMap(payload).also { it["success"] = true })
}

/** Dart FormatException 的等价物（结构漂移信号，由 amapGet 转 AMAP_PARSE_ERROR）。 */
private class ParseException(message: String) : Exception(message)

// ---------------------------------------------------------------------------
// geo_current：设备当前绝对坐标
// ---------------------------------------------------------------------------

internal class GeoCurrentSub(
    private val sensor: LocationSensorProvider,
    private val http: GeoHttpProvider,
) : SubAction {
    override val name = "geo_current"

    override val description =
        "获取当前绝对坐标（经纬度 + 水平精度 + 时间戳），可用 coordSystem 指定输出坐标系" +
            "（缺省按来源原生系输出）。定位链：GPS 传感器优先；**无定位权限/硬件时回退 " +
            "IP 定位**（source=ip，GCJ-02 粗定位，无 accuracy 与实时时间戳）。" +
            "两级皆失败返回 PERMISSION_DENIED。"

    override val paramSignature = "geo_current(coordSystem?: \"WGS84\"|\"GCJ02\"|\"BD09\") [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val reading = sensor.current()
        if (reading != null) {
            val from = systemOf(reading.coordSystem)
            // 未显式指定目标系时按传感器原生系原样输出，避免多余一次数值往返。
            val requested = if (params["coordSystem"] is String) systemOf(params["coordSystem"]) else from
            val p = CoordConvert.normalize(GeoPoint(reading.lat, reading.lng), from, requested)
            val payload = LinkedHashMap<String, Any?>()
            payload["success"] = true
            payload["lat"] = p.lat
            payload["lng"] = p.lng
            payload["accuracy"] = reading.accuracy
            payload["coordSystem"] = nameOf(requested)
            payload["timestamp"] = reading.timestamp
            payload["source"] = "gps"
            if (reading.altitude != null) payload["altitude"] = reading.altitude
            return jsonSuccess(payload)
        }
        // GPS 失败 → IP 定位兜底（fail-closed：IP 也失败才报错，不编造坐标）。
        val ip = ipLocateOrNull()
            ?: return err("PERMISSION_DENIED", "无定位权限或定位硬件不可用（IP 定位兜底亦失败）")
        val requested = if (params["coordSystem"] is String) {
            systemOf(params["coordSystem"])
        } else {
            CoordSystem.GCJ02 // IP 定位原生 GCJ-02，缺省不再绕一道换算。
        }
        val p = CoordConvert.normalize(GeoPoint(ip.second, ip.first), CoordSystem.GCJ02, requested)
        val payload = LinkedHashMap<String, Any?>()
        payload["success"] = true
        payload["lat"] = p.lat
        payload["lng"] = p.lng
        payload["coordSystem"] = nameOf(requested)
        payload["source"] = "ip"
        if (ip.third != null) payload["province"] = ip.third
        if (ip.fourth != null) payload["city"] = ip.fourth
        if (ip.fifth != null) payload["adcode"] = ip.fifth
        return jsonSuccess(payload)
    }

    /** IP 定位（高德 `/v3/ip`）：成功回 `(lng, lat, province, city, adcode)` 中心点；
     *  任何失败（Key 缺失 / 网络失败 / 结构漂移）收敛为 null——兜底路径不把
     *  兜底失败伪装成第二优先级成功。
     */
    private fun ipLocateOrNull(): Quintuple? = try {
        val body = http.get("/v3/ip", emptyMap())
        if (body["status"]?.toString() != "1") null
        else {
            val center = rectangleCenter(body["rectangle"]?.toString())
                ?: return null
            fun str(v: Any?): String? = (v as? String)?.trim()?.ifEmpty { null }
            Quintuple(
                center.lng,
                center.lat,
                str(body["province"]),
                str(body["city"]),
                str(body["adcode"]),
            )
        }
    } catch (e: Exception) {
        null
    }
}

private class Quintuple(
    val first: Double,
    val second: Double,
    val third: String?,
    val fourth: String?,
    val fifth: String?,
)

/** 高德 `/v3/ip` 的 `rectangle`（`"lng1,lat1;lng2,lat2"`）→ 中心点；漂移/缺失返 null。 */
private fun rectangleCenter(raw: String?): GeoPoint? {
    if (raw == null) return null
    val parts = raw.split(";")
    if (parts.size != 2) return null
    val a = parseLocationString(parts[0])
    val b = parseLocationString(parts[1])
    if (a == null || b == null) return null
    return GeoPoint((a.lat + b.lat) / 2, (a.lng + b.lng) / 2)
}

// ---------------------------------------------------------------------------
// geo_ip_locate：IP 定位兜底原语（geo_current 末级回退的独立入口）
// ---------------------------------------------------------------------------

internal class GeoIpLocateSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_ip_locate"

    override val description =
        "IP 定位兜底（高德 /v3/ip，按网络出口 IP 粗定位）：返回 GCJ-02 坐标" +
            "（rectangle 中心点）与省/市/区划码。精度远低于 GPS（城市级），" +
            "适用于无定位权限/室内漂移场景；解析失败 fail-closed 报错，不编造坐标。" +
            "geo_current 已内置本能力作末级回退，通常无需单独调用。"

    override val paramSignature = "geo_ip_locate() [无入参]"

    override fun execute(params: Map<String, Any?>): SubActionResult = amapGet(
        http,
        "/v3/ip",
        emptyMap(),
    ) { body ->
        val center = rectangleCenter(body["rectangle"]?.toString())
            ?: throw ParseException("IP 定位缺少 rectangle（无法取中心点）")
        fun str(v: Any?): String? = (v as? String)?.trim()?.ifEmpty { null }
        // 高德对无法识别城市的场景会把 city 返回为空数组——归一为缺省不出键。
        buildMap<String, Any?> {
            put("lat", center.lat)
            put("lng", center.lng)
            put("coordSystem", "GCJ02")
            put("source", "ip")
            if (str(body["province"]) != null) put("province", str(body["province"]))
            if (str(body["city"]) != null) put("city", str(body["city"]))
            if (str(body["adcode"]) != null) put("adcode", str(body["adcode"]))
        }
    }
}

// ---------------------------------------------------------------------------
// geo_compass：磁力计方位角与八方位
// ---------------------------------------------------------------------------

internal class GeoCompassSub(private val sensor: LocationSensorProvider) : SubAction {
    override val name = "geo_compass"

    override val description =
        "获取磁力计航向角（0°~360°，正北为 0，顺时针）与八方位中文名（正北/东北/…）。" +
            "无磁力计硬件返回 PERMISSION_DENIED。"

    override val paramSignature = "geo_compass() [无入参]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val reading = sensor.compass()
            ?: return err("PERMISSION_DENIED", "无磁力计权限或传感器不可用")
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "heading" to reading.heading,
                "direction" to com.goodhub.goodtools.core.mcp.compassDirection(reading.heading),
                "accuracy" to reading.accuracy,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// geo_distance：直线 / 道路测距
// ---------------------------------------------------------------------------

internal class GeoDistanceSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_distance"

    override val description =
        "两点测距。mode=straight 纯 Haversine 球面直线距离（本地纯算，**不依赖网络与 Key**）；" +
            "mode=road 走高德驾车距离与耗时（需 Key，并与 geo_route 同口径）。" +
            "时常配合 geo_static_map 出图、math_utility.calc_eval 算打车费用。"

    override val paramSignature =
        "geo_distance(from: {lat,lng}, to: {lat,lng}, mode?: \"straight\"|\"road\", " +
            "coordSystem?: \"WGS84\"|\"GCJ02\") [必填: from, to]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val from = parsePoint(params["from"])
        val to = parsePoint(params["to"])
        if (from == null || to == null) {
            return err("MISSING_ARGUMENT", "缺少必填参数 from / to（形如 {\"lat\": 39.9, \"lng\": 116.4}）")
        }
        val mode = params["mode"] as? String ?: "straight"
        if (mode != "straight" && mode != "road") {
            return err("INVALID_ARGUMENT", "未知 mode=\"$mode\"（仅支持 straight | road）")
        }

        if (mode == "straight") {
            // 球面大圆距离：与坐标系口径无关（GCJ 偏移同量级于 algorithm 精度外）。
            return jsonSuccess(
                linkedMapOf(
                    "success" to true,
                    "meters" to CoordConvert.haversineMeters(from, to),
                    "mode" to "straight",
                ),
            )
        }

        // road：归一化到 GCJ-02 后取驾车路径距离（与高德 Web 服务强绑定，缺 Key 必失败）。
        val fromSys = systemOf(params["coordSystem"])
        val gFrom = CoordConvert.normalize(from, fromSys, CoordSystem.GCJ02)
        val gTo = CoordConvert.normalize(to, fromSys, CoordSystem.GCJ02)
        return amapGet(
            http,
            "/v3/direction/driving",
            linkedMapOf("origin" to locQuery(gFrom), "destination" to locQuery(gTo)),
        ) { body ->
            val r = parseRouteBody(body)
            if (r["distanceMeters"] == null) {
                throw ParseException("驾车路径缺少 distance")
            }
            buildMap<String, Any?> {
                put("meters", r["distanceMeters"])
                put("mode", "road")
                if (r["durationSec"] != null) put("durationSec", r["durationSec"])
            }
        }
    }
}

// ---------------------------------------------------------------------------
// geo_geocode：地址 → 坐标
// ---------------------------------------------------------------------------

internal class GeoGeocodeSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_geocode"

    override val description =
        "正向地理编码：地名/结构化地址 → 经纬度坐标（**GCJ-02**）与所属省市区。" +
            "传 city 可限定城市提升命中率；结果经纬度可直接喂给 geo_route / geo_static_map 的起终点。"

    override val paramSignature = "geo_geocode(address: string, city?: string) [必填: address]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val address = params["address"]
        if (address !is String || address.isBlank()) {
            return err("MISSING_ARGUMENT", "缺少必填参数 address（地址/地名字符串）")
        }
        val city = params["city"]
        val query = linkedMapOf("address" to address.trim())
        if (city is String && city.isNotBlank()) query["city"] = city.trim()

        return amapGet(http, "/v3/geocode/geo", query) { body ->
            @Suppress("UNCHECKED_CAST")
            val raw = (body["geocodes"] as? List<Any?>) ?: emptyList<Any?>()
            val results = raw.mapNotNull { e ->
                val m = e as? Map<*, *> ?: return@mapNotNull null
                val loc = parseLocationString(m["location"])
                buildMap<String, Any?> {
                    if (loc != null) {
                        put("lat", loc.lat)
                        put("lng", loc.lng)
                    }
                    put("formattedAddress", m["formatted_address"])
                    put("province", m["province"])
                    put("city", m["city"])
                    put("district", m["district"])
                }
            }
            linkedMapOf<String, Any?>("count" to results.size, "results" to results)
        }
    }
}

// ---------------------------------------------------------------------------
// geo_reverse：坐标 → 详细地址
// ---------------------------------------------------------------------------

internal class GeoReverseSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_reverse"

    override val description =
        "逆向地理编码：经纬度 → 格式化地址、省市县镇行政区划与周边代表性 POI。" +
            "入参 coordSystem 缺省按 GPS 原生 WGS-84 解释，内核自动归一化到 GCJ-02 再查高德。"

    override val paramSignature =
        "geo_reverse(lat: number|string, lng: number|string, " +
            "coordSystem?: \"WGS84\"|\"GCJ02\"|\"BD09\") [必填: lat, lng]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val lat = parseDouble(params["lat"])
        val lng = parseDouble(params["lng"])
        if (lat == null || lng == null) {
            return err("MISSING_ARGUMENT", "缺少必填参数 lat / lng（数值或可解析数字串）")
        }
        val g = CoordConvert.normalize(GeoPoint(lat, lng), systemOf(params["coordSystem"]), CoordSystem.GCJ02)

        return amapGet(
            http,
            "/v3/geocode/regeo",
            linkedMapOf("location" to locQuery(g), "extensions" to "all"),
        ) { body ->
            val regeo = (body["regeocode"] as? Map<*, *>)
                ?: throw ParseException("缺少 regeocode 字段")
            val comp = (regeo["addressComponent"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
            val pois = (regeo["pois"] as? List<Any?>) ?: emptyList<Any?>()
            val firstPoi = pois.firstOrNull()?.let { (it as? Map<*, *>)?.get("name") }
            buildMap<String, Any?> {
                put("formattedAddress", regeo["formatted_address"])
                put("province", comp["province"])
                put("city", comp["city"])
                put("district", comp["district"])
                put("town", comp["township"])
                if (firstPoi != null) put("poiName", firstPoi)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// geo_search_poi：关键字 POI 检索
// ---------------------------------------------------------------------------

internal class GeoSearchPoiSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_search_poi"

    override val description =
        "关键字 POI 检索（高德搜索服务）。传 city 限定城市、传 near 做周边检索（坐标按 coordSystem" +
            " 解释后归一化到 GCJ-02）。返回 POI 名称/类型/地址/经纬度，可直接作 geo_route 的终点输入。"

    override val paramSignature =
        "geo_search_poi(keywords: string, city?: string, near?: {lat,lng}, " +
            "coordSystem?: \"WGS84\"|\"GCJ02\"|\"BD09\", radius?: number) [必填: keywords]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val keywords = params["keywords"]
        if (keywords !is String || keywords.isBlank()) {
            return err("MISSING_ARGUMENT", "缺少必填参数 keywords（检索关键字）")
        }
        val city = params["city"]
        val near = parsePoint(params["near"])
        val radius = parseInt(params["radius"])

        val query = linkedMapOf("keywords" to keywords.trim())
        if (city is String && city.isNotBlank()) query["city"] = city.trim()
        var aroundLocation: String? = null
        if (near != null) {
            val g = CoordConvert.normalize(near, systemOf(params["coordSystem"]), CoordSystem.GCJ02)
            aroundLocation = locQuery(g)
            query["location"] = aroundLocation
        }
        if (radius != null && radius > 0) query["radius"] = "$radius"

        // 传 near = 周边检索（/v3/place/around，radius 生效）；否则城市关键字检索
        // （/v3/place/text——text 端点不吃 location/radius，错端点等于静默失效）。
        return amapGet(
            http,
            if (aroundLocation != null) "/v3/place/around" else "/v3/place/text",
            query,
        ) { body ->
            @Suppress("UNCHECKED_CAST")
            val raw = (body["pois"] as? List<Any?>) ?: emptyList<Any?>()
            val pois = raw.mapNotNull { e ->
                val m = e as? Map<*, *> ?: return@mapNotNull null
                val loc = parseLocationString(m["location"])
                buildMap<String, Any?> {
                    put("id", m["id"])
                    put("name", m["name"])
                    put("type", m["type"])
                    put("address", m["address"])
                    if (loc != null) {
                        put("lat", loc.lat)
                        put("lng", loc.lng)
                    }
                    if (m["distance"] != null) put("distance", num(m["distance"]))
                }
            }
            linkedMapOf<String, Any?>("count" to pois.size, "pois" to pois)
        }
    }
}

// ---------------------------------------------------------------------------
// geo_route：多模态路径规划
// ---------------------------------------------------------------------------

internal class GeoRouteSub(private val http: GeoHttpProvider) : SubAction {
    override val name = "geo_route"

    override val description =
        "多模态路径规划（driving 驾车 / walking 步行 / bicycling 骑行 / transit 公交），" +
            "出总耗时、总距离、驾车打车费用与关键转向步骤。" +
            "注意：mode=transit 时 city 缺省会由起点坐标自动逆推（逆推未果才返回 MISSING_ARGUMENT）。" +
            "算打车/油费或 ETA 常配合 math_utility.calc_eval，出图配合 geo_static_map。"

    override val paramSignature =
        "geo_route(from: {lat,lng}, to: {lat,lng}, mode: \"driving\"|\"walking\"|\"bicycling\"|\"transit\", " +
            "strategy?: number, city?: string, coordSystem?: \"WGS84\"|\"GCJ02\"|\"BD09\") " +
            "[必填: from, to, mode]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val from = parsePoint(params["from"])
        val to = parsePoint(params["to"])
        if (from == null || to == null) {
            return err("MISSING_ARGUMENT", "缺少必填参数 from / to（形如 {\"lat\": 39.9, \"lng\": 116.4}）")
        }
        val mode = params["mode"]
        if (mode !is String || mode !in ROUTE_MODES) {
            return err("INVALID_ARGUMENT", "缺少或非法参数 mode（仅支持 ${ROUTE_MODES.joinToString(" / ")}）")
        }
        val cityParam = params["city"]
        val sys = systemOf(params["coordSystem"])
        val gFrom = CoordConvert.normalize(from, sys, CoordSystem.GCJ02)
        val gTo = CoordConvert.normalize(to, sys, CoordSystem.GCJ02)

        // transit 的 city（高德公交换乘强制）：缺省时由起点坐标逆推（geo.md「缺则内核自动逆推」承诺）；
        // 逆推失败不静默兜底——保留显式 MISSING_ARGUMENT 并说明已尝试逆推。
        val resolvedCity: String? = if (cityParam is String && cityParam.isNotBlank()) {
            cityParam.trim()
        } else if (mode == "transit") {
            deriveCityFromReverse(http, gFrom)
        } else {
            null
        }
        if (mode == "transit" && resolvedCity == null) {
            return err(
                "MISSING_ARGUMENT",
                "mode=transit 时 city 必填（高德公交换乘强制要求城市名）；" +
                    "已尝试由起点坐标自动逆推未果（起点可能位于高德无法识别行政区划的区域），" +
                    "请显式传 city 或先调用 geo_reverse 核对起点所在城市",
            )
        }

        val strategy = parseInt(params["strategy"])

        val query = linkedMapOf(
            "origin" to locQuery(gFrom),
            "destination" to locQuery(gTo),
        )
        if (strategy != null) query["strategy"] = "$strategy"
        if (mode == "transit") {
            // 判空收在本分支内：transit 走到这里 resolvedCity 必非空，smart cast 后入 String 查询。
            if (resolvedCity == null) {
                return err("MISSING_ARGUMENT", "mode=transit 时 city 解析为空")
            }
            query["city"] = resolvedCity
        }

        return amapGet(http, directionPath(mode), query) { body ->
            val r = parseRouteBody(body)
            LinkedHashMap<String, Any?>().apply {
                put("mode", mode)
                putAll(r)
            }
        }
    }
}

private fun directionPath(mode: String): String = when (mode) {
    "walking" -> "/v3/direction/walking"
    "bicycling" -> "/v3/direction/bicycling"
    "transit" -> "/v3/direction/transit/integrated"
    else -> "/v3/direction/driving"
}

/** 由起点坐标（GCJ-02）逆推城市名（transit city 缺省自愈）：调 `/v3/geocode/regeo`
 *  取 `addressComponent.city`。高德对无法识别城市的场景会把 city 返回为空数组——
 *  空值/缺失/任何调用异常一律视为逆推失败返 null，由调用方显式报 MISSING_ARGUMENT
 *  （说明已尝试逆推，不静默兜底）。 */
private fun deriveCityFromReverse(http: GeoHttpProvider, gFrom: GeoPoint): String? {
    val body: Map<String, Any?> = try {
        http.get("/v3/geocode/regeo", linkedMapOf("location" to locQuery(gFrom)))
    } catch (e: Exception) {
        return null
    }
    val comp = (body["regeocode"] as? Map<*, *>)?.get("addressComponent") as? Map<*, *> ?: return null
    return (comp["city"] as? String)?.trim()?.takeIf { it.isNotBlank() }
}

/** 解析高德路径响应（driving/walking/bicycling 走 `route.paths`，transit 走 `route.transits`），
 *  统一出 `{distanceMeters, durationSec, steps[], taxiCost?}`。
 *
 *  结构漂移抛 [ParseException]，由 amapGet 转成 `AMAP_PARSE_ERROR`——**不以 0 / 空列表兜底**。
 */
private fun parseRouteBody(body: Map<String, Any?>): Map<String, Any?> {
    val route = (body["route"] as? Map<*, *>) ?: throw ParseException("缺少 route 字段")
    val paths = (route["paths"] as? List<Any?>) ?: emptyList<Any?>()
    val transits = (route["transits"] as? List<Any?>) ?: emptyList<Any?>()
    val candidates = paths + transits
    if (candidates.isEmpty() || candidates.first() !is Map<*, *>) {
        throw ParseException("route 下无 paths / transits 段")
    }
    val host = candidates.first() as Map<*, *>

    val distanceMeters = num(host["distance"])
    val durationSec = num(host["duration"])
    if (distanceMeters == null && durationSec == null) {
        throw ParseException("路径段缺少 distance / duration")
    }

    val rawSteps = (host["steps"] as? List<Any?>) ?: emptyList<Any?>()
    val steps = rawSteps.mapNotNull { s ->
        if (s !is Map<*, *>) return@mapNotNull null
        linkedMapOf<String, Any?>(
            "instruction" to s["instruction"],
            "distance" to num(s["distance"]),
            "duration" to num(s["duration"]),
        )
    }

    val taxiCost = route["taxi_cost"] ?: host["cost"]
    return buildMap<String, Any?> {
        put("distanceMeters", distanceMeters)
        put("durationSec", durationSec)
        put("steps", steps)
        if (taxiCost != null) put("taxiCost", num(taxiCost))
    }
}

// ---------------------------------------------------------------------------
// geo_static_map：静态图 URL（免 Native SDK 渲染）
// ---------------------------------------------------------------------------

internal class GeoStaticMapSub(
    /** 静态图所需的 Web 服务 Key（**配置懒读，不给 LLM 露出入参**）。 */
    private val webKeyReader: (() -> String?)?,
    /** 设置里的数字签名密钥；单次调用可用 params.secret 覆盖。 */
    private val secretReader: (() -> String?)?,
) : SubAction {
    override val name = "geo_static_map"

    override val description =
        "生成高德静态地图切片 URL（轻量预览图，移动端免 Native 3D SDK 即可渲染），支持中心点/缩放/" +
            "标记点/折线轨迹。入参坐标按 GCJ-02 解释（可由 coordSystem 声明来源，内核归一化）；" +
            "paths 自动 RDP 抽稀至 ≤80 点防 URL 超 2048（HTTP 414）；" +
            "传 autoFit 或 bounds 时按点集逆算最佳 zoom，无需手工猜缩放。" +
            "常作为 geo_route / geo_search_poi 结果的可视化输出。"

    override val paramSignature =
        "geo_static_map(center?: {lat,lng}, zoom?: int, size?: string, markers?: [{lat,lng,size?,color?,label?}], " +
            "paths?: [{points:[{lat,lng}], weight?, color?, transparency?}], autoFit?: bool, " +
            "bounds?: {minLat,minLng,maxLat,maxLng}, coordSystem?: \"WGS84\"|\"GCJ02\", secret?: string) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        // 不同于其它 geo 动作：URL 拼装不经过 GeoHttpProvider，故 Key 缺失须在此显式拦。
        val webKey = webKeyReader?.invoke()?.trim().orEmpty()
        if (webKey.isEmpty()) {
            return err("ERR_AMAP_KEY_MISSING", "高德 Web 服务 Key 未配置（静态图出图需 amap_web_key）")
        }
        val fallbackSecret = secretReader?.invoke()
        val zoom = parseInt(params["zoom"])
        val size = parseSize(params["size"])
        val markers = parseMarkers(params["markers"])
        val paths = parsePaths(params["paths"])
        val autoFit = parseBool(params["autoFit"]) ?: false
        val bounds = parseBounds(params["bounds"])
        val secret = if (params["secret"] is String) params["secret"] as String else fallbackSecret
        val coordSystem = systemOf(params["coordSystem"])

        val url = AmapStaticMap.buildUrl(
            key = webKey,
            center = parsePoint(params["center"]),
            zoom = zoom,
            size = size,
            markers = markers,
            paths = paths,
            coordSystem = coordSystem,
            secret = secret,
            autoFit = autoFit,
            bounds = bounds,
        )
        return jsonSuccess(linkedMapOf("success" to true, "url" to url))
    }

    /** 静态图尺寸 `"width*height"` → Pair。 */
    private fun parseSize(val0: Any?): Pair<Int, Int>? {
        if (val0 !is String) return null
        val parts = val0.split("*")
        if (parts.size != 2) return null
        val w = parts[0].trim().toIntOrNull()
        val h = parts[1].trim().toIntOrNull()
        if (w == null || h == null) return null
        return w to h
    }

    private fun parseMarkers(val0: Any?): List<StaticMapMarker> {
        val out = mutableListOf<StaticMapMarker>()
        if (val0 !is List<*>) return out
        for (raw in val0) {
            if (raw !is Map<*, *>) continue
            // 既接受 {point:{lat,lng},...}，也接受平铺 {lat,lng,...}。
            val p = parsePoint(raw["point"] ?: raw) ?: continue
            out.add(
                StaticMapMarker(
                    point = p,
                    size = parseMarkerSize(raw["size"]),
                    color = parseColor(raw["color"]) ?: 0xFF0000,
                    label = raw["label"] as? String,
                ),
            )
        }
        return out
    }

    private fun parseMarkerSize(val0: Any?): MarkerSize {
        if (val0 !is String) return MarkerSize.mid
        return when (val0.trim().lowercase()) {
            "tiny" -> MarkerSize.tiny
            "small" -> MarkerSize.small
            "large" -> MarkerSize.large
            else -> MarkerSize.mid
        }
    }

    private fun parsePaths(val0: Any?): List<StaticMapPath> {
        val out = mutableListOf<StaticMapPath>()
        if (val0 !is List<*>) return out
        for (raw in val0) {
            if (raw !is Map<*, *>) continue
            val ptsRaw = (raw["points"] as? List<Any?>) ?: emptyList<Any?>()
            val pts = ptsRaw.mapNotNull { parsePoint(it) }
            if (pts.isEmpty()) continue
            out.add(
                StaticMapPath(
                    pts,
                    weight = parseInt(raw["weight"]) ?: 5,
                    color = parseColor(raw["color"]) ?: 0x0000FF,
                    transparency = parseDouble(raw["transparency"]) ?: 1.0,
                ),
            )
        }
        return out
    }

    private fun parseBounds(val0: Any?): LatLngBounds? {
        if (val0 !is Map<*, *>) return null
        val minLat = parseDouble(val0["minLat"])
        val minLng = parseDouble(val0["minLng"])
        val maxLat = parseDouble(val0["maxLat"])
        val maxLng = parseDouble(val0["maxLng"])
        if (minLat == null || minLng == null || maxLat == null || maxLng == null) {
            return null
        }
        return LatLngBounds(
            minLat = minLat,
            minLng = minLng,
            maxLat = maxLat,
            maxLng = maxLng,
        )
    }

    /** 颜色：接受 int 或 `'0xFF0000'` / `'#FF0000'` 字符串。 */
    private fun parseColor(val0: Any?): Int? {
        if (val0 is Int) return val0
        if (val0 !is String) return null
        val s = val0.trim().uppercase().replaceFirst("#", "0X")
        val hex = if (s.startsWith("0X")) s.substring(2) else s
        if (hex.isEmpty() || hex.length > 8) return null
        return hex.toIntOrNull(16)
    }
}

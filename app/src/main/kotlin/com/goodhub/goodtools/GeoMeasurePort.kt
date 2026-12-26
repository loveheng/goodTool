// 测距结果类型化端口：读走 GeoMeasureStore，写组装用户命令交
// CommandGateway.dispatchUser（唯一写入口，R1/R5 同收藏端口口径）。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.GeoMeasureStore
import com.goodhub.goodtools.core.service.MeasurePoint
import com.goodhub.goodtools.core.service.SavedMeasure

data class MeasureWriteResult(
    val ok: Boolean,
    val measures: List<SavedMeasure>,
    val errorCode: String? = null,
    val message: String? = null,
)

class GeoMeasurePort(
    private val store: GeoMeasureStore,
    private val gateway: CommandGateway,
) {
    fun list(): List<SavedMeasure> = store.listMeasures()

    fun save(points: List<Pair<Double, Double>>, distanceText: String, segTexts: List<String> = emptyList()): MeasureWriteResult {
        val payload = linkedMapOf<String, Any?>(
            "points" to points.map { linkedMapOf<String, Any?>("lat" to it.first, "lng" to it.second) },
            "distanceText" to distanceText,
            "segTexts" to segTexts,
        )
        return write("user_geo_measure_save", payload)
    }

    fun delete(id: String): MeasureWriteResult = write("user_geo_measure_delete", mapOf("id" to id))

    private fun write(name: String, payload: Map<String, Any?>): MeasureWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return MeasureWriteResult(
            ok = result.ok,
            measures = list(),
            errorCode = result.errorCode,
            message = result.message,
        )
    }
}

/** UI 侧便利映射：SavedMeasure → (lat, lng) 对列（画布折线入参）。 */
fun SavedMeasure.latLngPairs(): List<Pair<Double, Double>> = points.map { it.lat to it.lng }

/** 取点列（去掉 data class 访问噪音）。 */
fun SavedMeasure.pointList(): List<MeasurePoint> = points

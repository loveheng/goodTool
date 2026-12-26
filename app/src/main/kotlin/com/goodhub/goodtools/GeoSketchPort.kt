// 徒手画线类型化端口：读走 GeoSketchStore，写组装用户命令交
// CommandGateway.dispatchUser（唯一写入口，R1/R5 同测距端口口径）。
package com.goodhub.goodtools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.service.GeoSketchStore
import com.goodhub.goodtools.core.service.SavedSketch

data class SketchWriteResult(
    val ok: Boolean,
    val sketches: List<SavedSketch>,
    val errorCode: String? = null,
    val message: String? = null,
)

class GeoSketchPort(
    private val store: GeoSketchStore,
    private val gateway: CommandGateway,
) {
    fun list(): List<SavedSketch> = store.listSketches()

    fun save(points: List<Pair<Double, Double>>, lengthText: String): SketchWriteResult {
        val payload = linkedMapOf<String, Any?>(
            "points" to points.map { linkedMapOf<String, Any?>("lat" to it.first, "lng" to it.second) },
            "lengthText" to lengthText,
        )
        return write("user_geo_sketch_save", payload)
    }

    fun delete(id: String): SketchWriteResult = write("user_geo_sketch_delete", mapOf("id" to id))

    private fun write(name: String, payload: Map<String, Any?>): SketchWriteResult {
        val result = gateway.dispatchUser(Command(name, payload))
        return SketchWriteResult(
            ok = result.ok,
            sketches = list(),
            errorCode = result.errorCode,
            message = result.message,
        )
    }
}

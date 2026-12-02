package com.foodrescue.geography

import java.util.zip.GZIPInputStream
import kotlin.math.roundToLong

enum class WardPinStatus { MATCH, MISMATCH, UNKNOWN }
data class WardPinResult(val status: WardPinStatus, val actualWard: String? = null)

object WardBoundaries {
    private val polygons by lazy {
        val stream = checkNotNull(javaClass.getResourceAsStream("/hcm-ward-polygons.txt.gz"))
        GZIPInputStream(stream).bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith('#') || it.isBlank() }.map { line ->
                val fields = line.split('|')
                val rings = fields.drop(1).map { ring -> BoundaryRing(ring.split(' ').map(String::toInt).toIntArray()) }
                fields.first() to WardPolygon(rings.first(), rings.drop(1))
            }.groupBy({ it.first }, { it.second })
        }.also { check(it.keys == HcmWards.entries.map { ward -> ward.code }.toSet()) }
    }

    fun checkPin(wardCode: String, latitude: Double, longitude: Double): WardPinResult {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return WardPinResult(WardPinStatus.UNKNOWN)
        val selected = HcmWards.entries.find { it.code == wardCode } ?: return WardPinResult(WardPinStatus.UNKNOWN)
        val x = (longitude * 10_000_000).roundToLong()
        val y = (latitude * 10_000_000).roundToLong()
        fun covers(ward: HcmWard) = polygons.getValue(ward.code).any { it.covers(x, y) }
        // A shared edge belongs to either adjoining ward. Prefer the ward the applicant selected.
        if (covers(selected)) return WardPinResult(WardPinStatus.MATCH, selected.name)
        val actual = HcmWards.entries.singleOrNull { it != selected && covers(it) }
        return if (actual == null) WardPinResult(WardPinStatus.UNKNOWN) else WardPinResult(WardPinStatus.MISMATCH, actual.name)
    }
}

internal enum class RingPosition { OUTSIDE, EDGE, INSIDE }

internal class WardPolygon(private val exterior: BoundaryRing, private val holes: List<BoundaryRing>) {
    fun covers(x: Long, y: Long) = exterior.position(x, y) != RingPosition.OUTSIDE &&
        holes.none { it.position(x, y) == RingPosition.INSIDE }
}

/** Closed WGS84 ring in microdegrees. Test at API precision (1e-7 degrees), including edges. */
internal class BoundaryRing(private val vertices: IntArray) {
    private val xs = vertices.indices.step(2)
    private val minX = xs.minOf { vertices[it] } * 10L
    private val maxX = xs.maxOf { vertices[it] } * 10L
    private val minY = xs.minOf { vertices[it + 1] } * 10L
    private val maxY = xs.maxOf { vertices[it + 1] } * 10L

    fun position(x: Long, y: Long): RingPosition {
        if (x !in minX..maxX || y !in minY..maxY) return RingPosition.OUTSIDE
        var inside = false
        for (i in 2 until vertices.size step 2) {
            val ax = vertices[i - 2] * 10L
            val ay = vertices[i - 1] * 10L
            val bx = vertices[i] * 10L
            val by = vertices[i + 1] * 10L
            val cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            if (cross == 0L && x in minOf(ax, bx)..maxOf(ax, bx) && y in minOf(ay, by)..maxOf(ay, by))
                return RingPosition.EDGE
            if ((ay > y) != (by > y) && (cross > 0) == (by > ay)) inside = !inside
        }
        return if (inside) RingPosition.INSIDE else RingPosition.OUTSIDE
    }
}

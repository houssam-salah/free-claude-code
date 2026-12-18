package com.presetcam.domain

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Human-readable exposure values, shared by the UI and the planner warnings. */
object ExposureFormat {
    private const val NANOS_PER_SECOND: Double = 1_000_000_000.0

    /** 1/1000, 1/125, 0.5s, 2s. Sub-second values are shown as the nearest reciprocal. */
    fun shutter(nanos: Long): String {
        require(nanos > 0) { "Exposure time must be positive" }
        val seconds = nanos / NANOS_PER_SECOND
        return if (seconds >= 0.4) {
            val rounded = (seconds * 10).roundToLong() / 10.0
            if (rounded == rounded.toLong().toDouble()) "${rounded.toLong()}s" else "${rounded}s"
        } else {
            "1/${(1.0 / seconds).roundToInt()}"
        }
    }

    fun ev(thirds: Int): String {
        val whole = thirds / 3
        val rest = kotlin.math.abs(thirds % 3)
        val sign = if (thirds > 0) "+" else if (thirds < 0) "−" else "±"
        val absWhole = kotlin.math.abs(whole)
        return when {
            thirds == 0 -> "±0"
            rest == 0 -> "$sign$absWhole"
            absWhole == 0 -> "$sign$rest/3"
            else -> "$sign$absWhole $rest/3"
        }
    }

    /** Standard shutter stops offered by the Pro dial, in nanoseconds (fast to slow). */
    val SHUTTER_STOPS_NANOS: List<Long> = listOf(
        8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2,
    ).map { (NANOS_PER_SECOND / it).roundToLong() } + listOf(0.5, 1.0, 2.0, 4.0, 8.0, 15.0, 30.0)
        .map { (it * NANOS_PER_SECOND).roundToLong() }

    val ISO_STOPS: List<Int> = listOf(50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200)
}

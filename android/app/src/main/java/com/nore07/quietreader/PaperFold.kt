package com.nore07.quietreader

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * A sheet wraps around a cylinder. Distances are measured along the paper,
 * starting where its flat front leaves the page, normal to the fold axis.
 */
internal class PaperFold(width: Float, height: Float, progress: Float, grip: Float, travelY: Float) {
    private val p = progress.coerceIn(0f, 1f)
    private val lift = (min(p, 1 - p) * 6f).coerceAtMost(1f)
    val radius = min(width * .068f, height * .092f) * lift
    val center = width * (1f - p) - radius * .43f
    val angle = ((grip - .5f) * 18f - travelY / width.coerceAtLeast(1f) * 26f)
        .coerceIn(-15f, 15f) * lift
    val arc = PI.toFloat() * radius

    fun project(distance: Float): Float = when {
        distance <= 0f -> distance
        distance >= arc -> arc - distance
        else -> radius * sin(distance / radius)
    }
}

internal fun commitTurn(fraction: Float, elapsedMs: Long): Boolean =
    fraction >= .24f || (fraction >= .10f && elapsedMs in 1..210 && fraction * 1000f >= .85f * elapsedMs)

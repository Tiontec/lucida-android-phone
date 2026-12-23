package com.littlekenzy.lumencam.rendering.pipeline

import com.littlekenzy.lumencam.rendering.GlassRegion
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.floor

/**
 * UI publishes immutable layouts. A busy renderer needs only the latest one,
 * including an empty layout when the panel disappears. The camera and the
 * queued preview refresh share a single GL thread.
 */
internal class GlassFrames {
    private val pending = AtomicBoolean(false)
    @Volatile var latest = emptyList<GlassBatch>()
        private set
    var displayed = latest

    fun submit(layout: List<GlassBatch>): Boolean {
        latest = layout
        return pending.compareAndSet(false, true)
    }

    fun needsRefresh(): Boolean {
        pending.set(false)
        return latest !== displayed
    }
}

/** Matches composite.frag. There is no limit on the number of batches. */
internal const val GLASS_BATCH_SIZE = 10

internal class GlassBatch(row: List<GlassRegion>, margin: Float) {
    val count = row.size
    val tune = row.first().tune
    val rects = FloatArray(count * 4)
    val radii = FloatArray(count)

    // A partially visible chip is drawn alone. Clip only the cut sides so
    // uncut sides still cast the original two-lobe shadow.
    val left = floor(row.minOf { if (it.clipLeft > it.left + 0.5f) it.clipLeft else it.left - margin }).toInt()
    val top = floor(row.minOf { if (it.clipTop > it.top + 0.5f) it.clipTop else it.top - margin }).toInt()
    val right = ceil(row.maxOf {
        if (it.clipRight < it.left + it.width - 0.5f) it.clipRight else it.left + it.width + margin
    }).toInt()
    val bottom = ceil(row.maxOf {
        if (it.clipBottom < it.top + it.height - 0.5f) it.clipBottom else it.top + it.height + margin
    }).toInt()

    init {
        row.forEachIndexed { i, g ->
            rects[i * 4] = g.left
            rects[i * 4 + 1] = g.top
            rects[i * 4 + 2] = g.width
            rects[i * 4 + 3] = g.height
            radii[i] = g.cornerRadius
        }
    }
}

/**
 * Keep the author's smooth union for neighbouring siblings. A parent and its
 * child must never share an SDF: min(parent, child) erases the inner contour.
 */
internal fun glassBatchesFor(regions: List<GlassRegion>, density: Float): List<GlassBatch> {
    val rows = mutableListOf<GlassBatch>()
    val row = ArrayList<GlassRegion>(GLASS_BATCH_SIZE)
    val margin = 28f * density.coerceAtLeast(1f)
    var bottom = 0f
    fun flush() {
        if (row.isEmpty()) return
        rows.add(GlassBatch(row, margin))
        row.clear()
        bottom = 0f
    }
    for (g in regions.sortedWith(compareBy<GlassRegion>({ it.layer }, { it.top }, { it.left }))) {
        if (g.width <= 0f || g.height <= 0f || g.clipRight <= g.clipLeft || g.clipBottom <= g.clipTop) continue
        val clipped = g.clipLeft > g.left + 0.5f || g.clipTop > g.top + 0.5f ||
            g.clipRight < g.left + g.width - 0.5f || g.clipBottom < g.top + g.height - 0.5f
        if (clipped || row.size == GLASS_BATCH_SIZE ||
            (row.isNotEmpty() && (row.first().tune != g.tune || row.first().layer != g.layer || g.top > bottom + 6f * density))
        ) flush()
        row.add(g)
        bottom = maxOf(bottom, g.top + g.height)
        if (clipped) flush()
    }
    flush()
    return rows
}

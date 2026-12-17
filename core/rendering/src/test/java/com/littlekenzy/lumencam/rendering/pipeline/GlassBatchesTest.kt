package com.littlekenzy.lumencam.rendering.pipeline

import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.domain.model.QualityProfile
import com.littlekenzy.lumencam.rendering.GlassRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassBatchesTest {
    @Test fun independentStylesSplitBatches() {
        val box = GlassRegion(0f,0f,30f,30f,12f)
        val custom = box.copy(tune=com.littlekenzy.lumencam.domain.model.GlassTune())
        assertEquals(2,glassBatchesFor(listOf(box,custom),1f).size)
        assertEquals(1,glassBatchesFor(listOf(custom,custom),1f).size)
    }

    @Test fun noScreenWideCapAndBuffersAgree() {
        val regions = List(37) { GlassRegion(50f * it, 50f, 42f, 42f, 21f) }
        val batches = glassBatchesFor(regions.reversed(), 1f)
        assertEquals(regions.size, batches.sumOf { it.count })
        assertTrue(batches.all { it.count <= GLASS_BATCH_SIZE && it.rects.size == 4 * it.count && it.radii.size == it.count })
        assertEquals(regions.map { it.left }, batches.flatMap { b -> List(b.count) { b.rects[it * 4] } })
    }

    @Test fun nestedButtonsAreNeverMergedIntoContainer() {
        val panel = GlassRegion(0f, 0f, 300f, 400f, 32f)
        val body = GlassRegion(10f, 70f, 220f, 240f, 26f, layer = 1)
        val first = GlassRegion(20f, 80f, 44f, 44f, 22f, layer = 2)
        val second = GlassRegion(72f, 80f, 44f, 44f, 22f, layer = 2)
        val batches = glassBatchesFor(listOf(second, panel, first, body), 2f)
        assertEquals(listOf(1, 1, 2), batches.map { it.count })
        assertEquals(listOf(32f, 26f, 22f), batches.map { it.radii.first() })
    }

    @Test fun clippingRetainsOriginalRadiusAndCenter() {
        val cut = GlassRegion(15f, 74f, 68f, 68f, 34f, clipTop = 105f)
        val hidden = GlassRegion(15f, 1f, 68f, 68f, 34f, clipTop = 69f)
        val batch = glassBatchesFor(listOf(hidden, cut), 2f).single()
        assertEquals(1, batch.count)
        assertEquals(105, batch.top)
        assertEquals(74f, batch.rects[1], 0f)
        assertEquals(68f, batch.rects[3], 0f)
        assertEquals(34f, batch.radii[0], 0f)
    }

    @Test fun everyTierHasOpticalGlassByDefault() {
        DeviceTier.entries.forEach { assertTrue(QualityProfile.forTier(it).glassRefraction) }
    }
}

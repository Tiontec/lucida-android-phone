package com.littlekenzy.lumencam.ui

import com.littlekenzy.lumencam.ui.gallery.dimensionsLabel
import com.littlekenzy.lumencam.ui.gallery.exposureLabel
import org.junit.Assert.*
import org.junit.Test

class MediaDetailsTest {
    @Test fun handlesScreenshotsAndMissingTags() {
        assertEquals("纵向 · 2:3", dimensionsLabel(320,480))
        assertEquals("方形 · 1:1", dimensionsLabel(1024,1024))
        assertEquals("横向 · 16:9", dimensionsLabel(3840,2160))
        assertNull(dimensionsLabel(0,480))
        assertNull(exposureLabel(Double.NaN))
        assertNull(exposureLabel(0.0))
        assertEquals("1/125 秒",exposureLabel(0.008))
        assertEquals("1.5 秒",exposureLabel(1.5))
    }
}

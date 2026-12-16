package com.littlekenzy.lumencam.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Jetpack Macrobenchmark suite verifying 60 fps UI smoothness, cold startup, Magic Eraser /
 * Clean Shot settings, and Live to Video editor preview & settings performance (Section 13).
 *
 * Run on a connected device via:
 *   ./gradlew :benchmark:connectedBenchmarkAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class LumenCamPerformanceBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupAndCameraPreviewFrames() = benchmarkRule.measureRepeated(
        packageName = "com.tiontec.lucida.camera",
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        startupMode = StartupMode.COLD,
    ) {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.descContains("Settings")), 5_000)
    }

    @Test
    fun openSettingsAndScrollMagicEraserAndLiveToVideoSections() = benchmarkRule.measureRepeated(
        packageName = "com.tiontec.lucida.camera",
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        startupMode = StartupMode.WARM,
    ) {
        startActivityAndWait()
        val settingsBtn = device.wait(Until.findObject(By.desc("Settings")), 5_000)
        settingsBtn?.click()
        device.wait(Until.hasObject(By.text("魔法橡皮擦与干净拍摄")), 4_000)
        device.swipe(500, 1600, 500, 400, 20)
        device.wait(Until.hasObject(By.text("实况转视频")), 4_000)
    }

    @Test
    fun openGalleryAndLaunchLiveToVideoEditorPreview() = benchmarkRule.measureRepeated(
        packageName = "com.tiontec.lucida.camera",
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        startupMode = StartupMode.WARM,
    ) {
        startActivityAndWait()
        val galleryBtn = device.wait(Until.findObject(By.descContains("Gallery")), 5_000)
        galleryBtn?.click()
        val makeVideoBtn = device.wait(Until.findObject(By.text("生成视频")), 4_000)
        makeVideoBtn?.click()
        device.wait(Until.hasObject(By.text("时长")), 4_000)
        // Exercise tab switching (Duration -> Quality -> Export) to verify steady 60 fps UI
        device.findObject(By.text("画质"))?.click()
        device.wait(Until.hasObject(By.text("分辨率")), 2_000)
        device.findObject(By.text("导出"))?.click()
        device.wait(Until.hasObject(By.text("导出摘要")), 2_000)
    }

    @Test
    fun openLutStudioScrollLibraryAndSwitchLookBuilderTabs() = benchmarkRule.measureRepeated(
        packageName = "com.tiontec.lucida.camera",
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        startupMode = StartupMode.WARM,
    ) {
        startActivityAndWait()
        val lutBtn = device.wait(Until.findObject(By.desc("打开 LUT 创意工坊")), 5_000)
        lutBtn?.click()
        device.wait(Until.hasObject(By.text("LUT 创意工坊")), 4_000)
        // Scroll library and exercise Look Builder + Community tabs for 60 fps verification
        device.swipe(500, 1500, 500, 400, 20)
        device.findObject(By.text("风格构建器"))?.click()
        device.wait(Until.hasObject(By.text("色彩")), 3_000)
        device.findObject(By.text("画质"))?.click()
        device.findObject(By.text("HDR"))?.click()
        device.findObject(By.text("电影感"))?.click()
        device.findObject(By.text("社区"))?.click()
        device.wait(Until.hasObject(By.text("Community LUTs (GitHub)")), 3_000)
    }
}

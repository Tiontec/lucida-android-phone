package com.littlekenzy.lumencam.ui.gallery

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Gainmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class AlbumDisplayInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun menuControlsAreIndependent() {
        val display = mutableStateOf(AlbumDisplay())
        compose.setContent {
            AlbumSettingsButton(display.value) { display.value = it }
        }
        compose.onNodeWithContentDescription("相册设置").performClick()
        compose.onNodeWithText("系统照片访问权限").assertExists()
        compose.onNodeWithText("消除与扩图模型").assertExists()
        compose.onNodeWithText("浏览、实况与玻璃材质").performClick()
        compose.onNodeWithText("显示 HDR").performClick()
        compose.runOnIdle { assertEquals(AlbumDisplay(hdr = false), display.value) }
        compose.onNodeWithText("显示 HDR").performClick()
        compose.runOnIdle { assertEquals(AlbumDisplay(), display.value) }
    }

    @Test fun jpegRGainmapIsNotSharedWithSdrOrWrittenBack() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("viewer-gainmap-", ".jpg", app.cacheDir)
        val loader = ImageLoader.Builder(app).build()
        try {
            val base = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.LTGRAY)
            }
            val gain = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
            base.gainmap = Gainmap(gain).apply {
                setRatioMin(1f, 1f, 1f)
                setRatioMax(2f, 2f, 2f)
                minDisplayRatioForHdrTransition = 1f
                displayRatioForFullHdr = 2f
            }
            file.outputStream().use { assertTrue(base.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            val original = file.readBytes()
            val item = MediaItem(1L, Uri.fromFile(file).toString(), MediaType.PHOTO,
                file.name, "image/jpeg", 0L, 128, 128, sizeBytes = file.length())
            fun decode(hdr: Boolean): Bitmap = runBlocking {
                val request = ImageRequest.Builder(app).data(item.uri).size(128,128).albumStill(item, hdr).build()
                val result = loader.execute(request) as SuccessResult
                (result.drawable as BitmapDrawable).bitmap
            }
            val full = decode(true)
            assertTrue(full.hasGainmap())
            assertFalse(decode(false).hasGainmap())
            assertTrue(full.hasGainmap())
            assertTrue(decode(true).hasGainmap())
            assertTrue(file.readBytes().contentEquals(original))
        } finally {
            loader.shutdown()
            file.delete()
        }
    }
}

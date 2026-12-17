package com.littlekenzy.lumencam.ui.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.littlekenzy.lumencam.data.media.MediaStoreRepository
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.theme.LumenTheme
import java.io.File
import kotlinx.coroutines.*

/** One shared preview and recorder make CameraX compose the two concurrent streams. */
class DualCaptureActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private var provider: ProcessCameraProvider? = null
    private var capture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var currentSession = 0
    private var ownsCamera = false
    private var boundCameras = emptyList<androidx.camera.core.Camera>()
    private var frontMain by mutableStateOf(false)
    private var streaming by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var recordingNow by mutableStateOf(false)
    private var message by mutableStateOf("正在连接前后摄像头…")
    private var failed by mutableStateOf(false)
    private var timer by mutableStateOf("00:00")
    private val executor by lazy { ContextCompat.getMainExecutor(this) }
    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (streaming && !recordingNow && !saving) startVideo(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        preview.previewStreamState.observe(this) {
            streaming = it == PreviewView.StreamState.STREAMING && ownsCamera && !failed
            if (streaming && !recordingNow && !saving) message = "前后双摄已就绪"
        }
        setContent {
            LumenTheme(darkTheme = true) {
                BackHandler { exitDual() }
                Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        GlassChip("返回", false, ::exitDual)
                        Text("前后双摄", color = Color.White)
                        GlassChip("交换画面", frontMain, {
                            if (streaming && !recordingNow && !saving) {
                                frontMain = !frontMain
                                bindPair()
                            }
                        })
                    }
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        AndroidView(factory = { preview }, modifier = Modifier.aspectRatio(9f / 16f))
                        if (failed) Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .85f)).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(message, color = Color.White)
                            TextButton(onClick = { connect() }) { Text("重新检测") }
                        }
                    }
                    Text(when {
                        failed -> "可返回使用单摄"
                        recordingNow -> "● $timer  $message"
                        else -> message
                    }, color = if (recordingNow) Color(0xFFFF7575) else Color.White,
                        modifier = Modifier.padding(12.dp))
                    Row(Modifier.padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        Button(onClick = ::takePhoto, enabled = streaming && !saving && !recordingNow,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD34D), contentColor = Color.Black)) {
                            Text("双摄拍照")
                        }
                        Button(onClick = {
                            when {
                                recordingNow -> stopVideo()
                                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> startVideo(true)
                                else -> requestMic.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }, enabled = (streaming || recordingNow) && !saving,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB72C38), contentColor = Color.White)) {
                            Text(if (recordingNow) "停止录像" else "双摄录像")
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        connect()
    }

    private fun connect() {
        if (Build.VERSION.SDK_INT < 30 || !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) {
            fail("这台设备未提供前后摄像头同时工作的能力。双摄需要 Android 11 或更高版本及硬件支持。")
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail("请先在系统设置中允许澄影相机使用摄像头。")
            return
        }
        failed = false
        val session = ++currentSession
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (session == currentSession && !isFinishing) {
                try {
                    provider = future.get()
                    bindPair()
                } catch (_: Exception) { fail("相机初始化失败，请关闭其他相机应用后重试。") }
            }
        }, executor)
    }

    private fun bindPair() {
        val p = provider ?: return
        releasePair()
        failed = false
        message = "正在连接前后摄像头…"
        val session = ++currentSession
        try {
            val pair = p.availableConcurrentCameraInfos.firstOrNull { group ->
                group.any { it.lensFacing == CameraSelector.LENS_FACING_FRONT } &&
                    group.any { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            } ?: return fail("设备没有可同时使用的前后摄像头组合。")
            val front = pair.first { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
            val rear = pair.first { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            val feed = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            val recorder = Recorder.Builder().setQualitySelector(
                QualitySelector.fromOrderedList(listOf(Quality.HD, Quality.SD),
                    FallbackStrategy.higherQualityOrLowerThan(Quality.HD))).build()
            val video = VideoCapture.withOutput(recorder)
            val useCases = UseCaseGroup.Builder().addUseCase(feed).addUseCase(video).build()
            val background = CompositionSettings.Builder().setAlpha(1f).setScale(1f, 1f).setOffset(0f, 0f).build()
            val inset = CompositionSettings.Builder().setAlpha(1f).setScale(.32f, .32f).setOffset(.60f, .60f).build()
            val main = if (frontMain) front else rear
            val small = if (frontMain) rear else front
            val configs = listOf(
                ConcurrentCamera.SingleCameraConfig(main.cameraSelector, useCases, background, this),
                ConcurrentCamera.SingleCameraConfig(small.cameraSelector, useCases, inset, this),
            )
            ownsCamera = true
            capture = video
            val cameras = p.bindToLifecycle(configs).cameras
            // A composited front/back pair is exposed as one logical Camera by CameraX.
            if (cameras.isEmpty() || !p.isConcurrentCameraModeOn) return fail("未能同时打开两个摄像头。")
            boundCameras = cameras
            cameras.forEach { camera ->
                camera.cameraInfo.cameraState.observe(this) { state ->
                    if (session == currentSession && state.error != null) {
                        fail("双摄连接中断，请关闭其他相机应用后重试。")
                    }
                }
            }
            preview.postDelayed({
                if (session == currentSession && !streaming) fail("双摄预览启动超时，请重试或返回单摄。")
            }, 8000L)
        } catch (_: Exception) {
            fail("当前相机组合无法同时预览和录像，请关闭其他相机应用后重试。")
        }
    }

    private fun takePhoto() {
        if (!streaming || saving || recordingNow) return
        val image = preview.bitmap ?: run { message = "预览还未就绪，请稍后再拍"; return }
        saving = true
        message = "正在保存双摄照片…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = File.createTempFile("dual-", ".jpg", cacheDir)
                    try {
                        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
                        val now = System.currentTimeMillis()
                        MediaStoreRepository(applicationContext).saveImage(file, "DUAL_$now.jpg", "image/jpeg", now)
                    } finally { file.delete() }
                }
                message = "双摄照片已保存到相册"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "保存照片失败，请检查存储空间" }
            finally { image.recycle(); saving = false }
        }
    }

    private fun startVideo(audio: Boolean) {
        val video = capture ?: return
        if (recordingNow || saving || !streaming) return
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "DUAL_${System.currentTimeMillis()}.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, MediaStoreRepository.RELATIVE_PATH)
        }
        val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
        try {
            val pending = video.output.prepareRecording(this, options)
            val sound = audio && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (sound) pending.withAudioEnabled()
            timer = "00:00"
            message = if (sound) "正在录像" else "正在无声录像"
            recordingNow = true
            recording = pending.start(executor) { event ->
                when (event) {
                    is VideoRecordEvent.Status -> {
                        val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000
                        timer = "%02d:%02d".format(seconds / 60, seconds % 60)
                    }
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        recordingNow = false
                        saving = false
                        if (!failed) message = if (event.hasError()) "录像未能完成，请检查存储空间或重试" else "双摄视频已保存到相册"
                    }
                }
            }
        } catch (_: Exception) {
            recordingNow = false
            message = "无法开始录像，请检查相机和麦克风权限"
        }
    }

    private fun stopVideo() {
        val active = recording ?: return
        recording = null
        saving = true
        message = "正在保存视频…"
        active.stop()
    }

    private fun fail(reason: String) {
        releasePair()
        failed = true
        message = reason
    }

    private fun releasePair() {
        ++currentSession
        stopVideo()
        streaming = false
        capture = null
        boundCameras.forEach { it.cameraInfo.cameraState.removeObservers(this) }
        boundCameras = emptyList()
        if (ownsCamera) provider?.unbindAll()
        ownsCamera = false
    }

    private fun exitDual() {
        if (recordingNow || saving) {
            stopVideo()
            Toast.makeText(this, "请等待保存完成", Toast.LENGTH_SHORT).show()
            return
        }
        releasePair()
        finish()
    }

    override fun onStop() {
        releasePair()
        super.onStop()
    }
}

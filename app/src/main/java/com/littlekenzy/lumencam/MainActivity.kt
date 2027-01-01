package com.littlekenzy.lumencam

import com.littlekenzy.lumencam.designsystem.glass.*
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.littlekenzy.lumencam.wave.SplashWaveOverlay
import androidx.compose.runtime.mutableStateOf
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlekenzy.lumencam.designsystem.theme.LumenTheme
import com.littlekenzy.lumencam.domain.model.ThemeMode
import com.littlekenzy.lumencam.feature.livetovideo.data.LiveToVideoSessionBridge
import com.littlekenzy.lumencam.feature.lutstudio.domain.LutStudioSessionBridge
import com.littlekenzy.lumencam.feature.lutstudio.worker.CommunityIndexRefreshWorker
import com.littlekenzy.lumencam.ui.components.UpdateDialog
import com.littlekenzy.lumencam.ui.navigation.LumenNavHost
import com.littlekenzy.lumencam.ui.settings.SettingsViewModel
import com.littlekenzy.lumencam.update.ManualCheckResult
import com.littlekenzy.lumencam.update.UpdateViewModel
import com.littlekenzy.lumencam.util.HardwareKeyBus
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var keyBus: HardwareKeyBus
    @Inject lateinit var liveToVideoBridge: LiveToVideoSessionBridge
    @Inject lateinit var lutStudioBridge: LutStudioSessionBridge

    private val incomingEditUri = mutableStateOf<String?>(null)
    private val incomingLiveToVideoTrigger = mutableStateOf(0)
    private val incomingLutStudioTrigger = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge: content draws behind status/navigation bars and display cutouts;
        // every screen applies WindowInsets explicitly.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        // 高刷屏：同分辨率下选最高刷新模式（不超过 120 Hz），取景和界面都更顺
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.let { display ->
            val current = display.mode
            display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight && it.refreshRate <= 121f }
                .maxByOrNull { it.refreshRate }
                ?.let { best -> window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId } }
        }
        setContent {
            val settingsVm: SettingsViewModel = hiltViewModel()
            val updateVm: UpdateViewModel = hiltViewModel()
            val settings by settingsVm.settings.collectAsStateWithLifecycle()
            val pendingUpdate by updateVm.pendingUpdate.collectAsStateWithLifecycle()
            val downloadState by updateVm.downloadState.collectAsStateWithLifecycle()
            val manualStatus by updateVm.manualStatus.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) {
                updateVm.checkOnStartup()
                if (settings.lutCommunityEnabled && settings.lutCommunityRefreshDays > 0) {
                    CommunityIndexRefreshWorker.schedule(
                        this@MainActivity,
                        wifiOnly = settings.lutCommunityWifiOnly,
                        intervalDays = settings.lutCommunityRefreshDays.toLong(),
                    )
                }
            }
            LaunchedEffect(manualStatus) {
                if (manualStatus is ManualCheckResult.UpdateFound) {
                    updateVm.consumeManualStatus()
                }
            }

            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            LumenTheme(
                darkTheme = dark,
                glassOpacity = settings.glassOpacity,
                glassReflectivity = settings.glassReflectivity,
            ) {
                // 恢复同一个拍摄页面时，不重播冷启动动画。
                var splashDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                GlassHost(dark) {
                LumenNavHost(
                    checkingUpdate = manualStatus is ManualCheckResult.Checking,
                    onCheckUpdate = { updateVm.checkManually() },
                    incomingEditUri = incomingEditUri.value,
                    onIncomingEditConsumed = { incomingEditUri.value = null },
                    incomingLiveToVideoTrigger = incomingLiveToVideoTrigger.value,
                    onIncomingLiveToVideoConsumed = { incomingLiveToVideoTrigger.value = 0 },
                    incomingLutStudioTrigger = incomingLutStudioTrigger.value,
                    onIncomingLutStudioConsumed = { incomingLutStudioTrigger.value = 0 },
                    liveToVideoBridge = liveToVideoBridge,
                )
                }
                val result = manualStatus as? ManualCheckResult.UpToDate
                val unavailable = manualStatus is ManualCheckResult.Unavailable
                if ((result != null || unavailable) && pendingUpdate == null) {
                    val notes = result?.notes.orEmpty().ifBlank { getString(R.string.installed_changes) }
                    val heading = if (unavailable) "暂时无法检查更新" else "已是最新版本"
                    val notice = when {
                        unavailable -> "未能连接到 GitHub 或读取发行信息，暂时无法确认是否有新版本。\n\n"
                        result?.ahead == true -> "安装版本高于 GitHub 最新正式版，以下为本机版本说明。\n\n"
                        else -> ""
                    }
                    AlertDialog(
                        onDismissRequest = updateVm::consumeManualStatus,
                        title = { Text(heading) },
                        text = { Text("${notice}澄影相机 v${BuildConfig.VERSION_NAME} · 本版更新\n\n$notes",
                            Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) },
                        confirmButton = { TextButton(onClick = updateVm::consumeManualStatus) { Text("知道了") } },
                        dismissButton = { if (unavailable) TextButton(onClick = updateVm::checkManually) { Text("重试") } },
                    )
                }
                pendingUpdate?.let { info ->
                    UpdateDialog(
                        info = info,
                        downloadState = downloadState,
                        onStartDownload = { updateVm.startDownload(info) },
                        onCancelDownload = { updateVm.cancelDownload() },
                        onRemindTomorrow = { updateVm.remindInOneDay() },
                        onDismiss = { updateVm.dismissForSession() },
                    )
                }
                // 波浪层放组合树最后 = 最上层，盖住导航内容；结束后整体移除
                if (!splashDone) {
                    SplashWaveOverlay(
                        onFinish = { splashDone = true },
                        enabled = settings.splashWave,
                        waveMode = settings.waveMode,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                if (uris.isNotEmpty()) {
                    liveToVideoBridge.stage(
                        LiveToVideoSessionBridge.LaunchPayload(
                            uris = uris.map { it.toString() },
                            titleHint = "分享的实况视频",
                        ),
                    )
                    incomingLiveToVideoTrigger.value++
                }
            }
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri == null && !sharedText.isNullOrBlank() && (sharedText.startsWith("https://") || sharedText.contains("github.com"))) {
                    lutStudioBridge.stageImport(emptyList(), pastedUrl = sharedText, initialTab = "IMPORTER")
                    incomingLutStudioTrigger.value++
                    return
                }
                if (uri == null) return
                val mime = intent.type.orEmpty().lowercase()
                val uriStr = uri.toString().lowercase()
                val looksLikeLut = mime == "application/zip" || mime == "application/octet-stream" ||
                    mime == "text/plain" || uriStr.endsWith(".cube") || uriStr.endsWith(".3dl") ||
                    uriStr.endsWith(".lmlut") || uriStr.endsWith(".csp") || uriStr.endsWith(".look") || uriStr.endsWith(".zip")
                when {
                    looksLikeLut -> {
                        lutStudioBridge.stageImport(listOf(uri.toString()), initialTab = "IMPORTER")
                        incomingLutStudioTrigger.value++
                    }
                    mime.startsWith("video/") -> {
                        liveToVideoBridge.stage(
                            LiveToVideoSessionBridge.LaunchPayload(
                                uris = listOf(uri.toString()),
                                titleHint = "分享的视频",
                            ),
                        )
                        incomingLiveToVideoTrigger.value++
                    }
                    else -> incomingEditUri.value = uri.toString()
                }
            }
            Intent.ACTION_VIEW -> {
                val dataUri = intent.data ?: return
                lutStudioBridge.stageImport(listOf(dataUri.toString()), initialTab = "IMPORTER")
                incomingLutStudioTrigger.value++
            }
            Intent.ACTION_EDIT -> {
                intent.data?.toString()?.let { incomingEditUri.value = it }
            }
        }
    }

    /** Volume keys act as a shutter (configurable) – consumed only when the camera listens. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_CAMERA) &&
            event.repeatCount == 0 && keyBus.tryEmitShutter()
        ) return true
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && keyBus.isListening) return true
        return super.onKeyDown(keyCode, event)
    }
}

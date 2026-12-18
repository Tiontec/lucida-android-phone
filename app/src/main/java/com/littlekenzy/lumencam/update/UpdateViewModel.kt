package com.littlekenzy.lumencam.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ManualCheckResult {
    data object Idle : ManualCheckResult
    data object Checking : ManualCheckResult
    data object Unavailable : ManualCheckResult
    data class UpToDate(val notes: String, val ahead: Boolean) : ManualCheckResult
    data class UpdateFound(val info: AppUpdateInfo) : ManualCheckResult

    companion object {
        fun forRelease(release: AppUpdateInfo?, currentVersion: String): ManualCheckResult {
            if (release == null) return Unavailable
            val order = VersionComparator.compare(release.versionName, currentVersion)
            return if (order > 0) UpdateFound(release)
            else UpToDate(if (order == 0) release.releaseNotes else "", order < 0)
        }
    }
}

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: GitHubUpdateChecker,
    private val downloader: ApkDownloader,
) : ViewModel() {

    private val _pendingUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val pendingUpdate: StateFlow<AppUpdateInfo?> = _pendingUpdate.asStateFlow()

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private val _manualStatus = MutableStateFlow<ManualCheckResult>(ManualCheckResult.Idle)
    val manualStatus: StateFlow<ManualCheckResult> = _manualStatus.asStateFlow()

    private var autoChecked = false
    private var manualRequested = false
    private var downloadJob: Job? = null

    fun checkOnStartup() {
        if (autoChecked) return
        autoChecked = true
        viewModelScope.launch {
            val update = checker.checkForUpdate(force = false)
            if (update != null && !manualRequested) {
                _downloadState.value = DownloadState.Idle
                _pendingUpdate.value = update
            }
        }
    }

    /** Manual check from Settings: if a newer APK is found, opens dialog & starts in-app download automatically. */
    fun checkManually() {
        if (_manualStatus.value == ManualCheckResult.Checking) return
        manualRequested = true
        _manualStatus.value = ManualCheckResult.Checking
        viewModelScope.launch {
            val update = try {
                checker.checkForUpdate(force = true)
            } catch (e: java.io.IOException) {
                _manualStatus.value = ManualCheckResult.Unavailable
                return@launch
            }
            val result = ManualCheckResult.forRelease(update, com.littlekenzy.lumencam.BuildConfig.VERSION_NAME)
            _manualStatus.value = result
            if (result is ManualCheckResult.UpdateFound) {
                _pendingUpdate.value = result.info
                if (result.info.apkDownloadUrl != null && _downloadState.value !is DownloadState.Downloading) {
                    startDownload(result.info)
                }
            }
        }
    }

    fun startDownload(info: AppUpdateInfo? = _pendingUpdate.value) {
        val target = info ?: return
        val apkUrl = target.apkDownloadUrl
        if (apkUrl.isNullOrBlank()) {
            _downloadState.value = DownloadState.Error("本次发布中没有 APK 文件")
            return
        }
        downloadJob?.cancel()
        _downloadState.value = DownloadState.Downloading(0L, target.apkSizeBytes ?: -1L)
        downloadJob = viewModelScope.launch {
            try {
                val file = downloader.download(
                    url = apkUrl,
                    tagName = target.tagName,
                    expectedSizeBytes = target.apkSizeBytes,
                    expectedDigest = target.sha256,
                ) { downloaded, total ->
                    _downloadState.value = DownloadState.Downloading(downloaded, total)
                }
                _downloadState.value = DownloadState.ReadyToInstall(file)
            } catch (_: CancellationException) {
                _downloadState.value = DownloadState.Idle
            } catch (t: Throwable) {
                _downloadState.value = DownloadState.Error(t.message ?: "下载更新失败")
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadState.value = DownloadState.Idle
    }

    fun consumeManualStatus() {
        _manualStatus.value = ManualCheckResult.Idle
    }

    fun remindInOneDay() {
        val current = _pendingUpdate.value ?: return
        cancelDownload()
        checker.remindInOneDay(current.tagName)
        _pendingUpdate.value = null
    }

    fun dismissForSession() {
        cancelDownload()
        _pendingUpdate.value = null
    }
}

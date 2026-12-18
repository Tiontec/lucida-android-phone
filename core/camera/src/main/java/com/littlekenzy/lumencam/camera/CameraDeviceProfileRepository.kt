package com.littlekenzy.lumencam.camera

import android.content.Context
import android.util.Log
import com.littlekenzy.lumencam.camera.capability.CameraCapabilityDetector
import com.littlekenzy.lumencam.domain.model.CameraCapabilities
import com.littlekenzy.lumencam.domain.model.DeviceProfile
import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.domain.model.DeviceTierClassifier
import com.littlekenzy.lumencam.domain.repository.DeviceProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Detects the device profile once per process (camera enumeration + tier scoring +
 * hardware specs) and caches it.
 */
class CameraDeviceProfileRepository(
    private val context: Context,
    private val detector: CameraCapabilityDetector,
) : DeviceProfileRepository {

    private val mutex = Mutex()
    @Volatile private var cached: DeviceProfile? = null

    /** Synchronous lookup used by controllers after the profile has been loaded. */
    fun capabilities(cameraId: String): CameraCapabilities? = cached?.capabilities?.get(cameraId)

    /** Detected tier, or null before detection finished. */
    fun cachedTier(): DeviceTier? = cached?.detectedTier

    override suspend fun profile(): DeviceProfile = cached ?: mutex.withLock {
        cached ?: detect().also { cached = it }
    }

    private suspend fun detect(): DeviceProfile {
        val result = withContext(Dispatchers.IO) { detector.detect() }
        val specs = withContext(Dispatchers.IO) { detector.readSpecs(result.capabilities.values) }
        val tier = DeviceTierClassifier.classify(specs)

        // CameraXController.start checks the requested extension for the selected
        // camera on demand. Do not initialize all OEM extension services on cold start.
        Log.i("DeviceProfile", "tier=$tier score=${DeviceTierClassifier.score(specs)} specs=$specs lenses=${result.lenses}")
        return DeviceProfile(specs, tier, result.lenses, result.capabilities)
    }
}

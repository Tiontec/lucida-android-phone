package com.littlekenzy.lumencam.ui.panorama

import android.content.Context
import android.graphics.Bitmap
import android.hardware.*
import android.hardware.camera2.CameraCharacteristics
import android.os.SystemClock
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.*

internal val plans=listOf("圆圈定位","圆圈定位＋定格照片","空间分格＋定格照片")
internal val lensNames=listOf("超广角","主摄","长焦")

internal class PanoSession(
    val host:ComponentActivity, val lib:SphereLibrary, val plan:Int, val dir:File,
    initial:List<Shot>, val frozen:MutableList<Bitmap>, initialLens:Int,
    initialFov:Double, private val saved:(Project)->Unit
):SensorEventListener {
    val preview=PreviewView(host).apply {
        implementationMode=PreviewView.ImplementationMode.COMPATIBLE
        scaleType=PreviewView.ScaleType.FILL_CENTER
    }
    private val sensors=host.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor=sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val executor=ContextCompat.getMainExecutor(host)
    private var provider:ProcessCameraProvider?=null
    private var camera:Camera?=null
    private var capture:ImageCapture?=null
    private var active=false
    private var epoch=0
    private var tracking:Job?=null
    private var measured:DoubleArray?=null
    private var offset=0.0
    private var stableSince=0L
    private var stableTarget=-1
    private var lastShot=0L
    private var stream=false
    private var calibrated=false
    private var standard=67.0
    private var oldFrame:IntArray?=null
    private var stitching:Job?=null
    var fov by mutableStateOf(initialFov)
    var targets by mutableStateOf(guide(initialFov))
    var shots by mutableStateOf(initial)
    var lens by mutableStateOf(initialLens)
    var ratios by mutableStateOf(listOf(1f,1f,1f))
    var r by mutableStateOf(pose(0.0,0.0))
    var busy by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var automatic by mutableStateOf(plan!=2)
    var progress by mutableStateOf(-1)
    var width by mutableStateOf(3072)
    var error by mutableStateOf("")
    var align by mutableStateOf(initial.isNotEmpty())
    val taken get()=shots.mapNotNull { it.target }.toSet()
    val next get()=taken.let { used -> targets.indices.firstOrNull { it !in used } }
    fun nearest():Int? {
        val used=taken
        return targets.indices.filterNot { it in used }.minByOrNull { targets[it].angle(r) }
    }
    init {
        preview.previewStreamState.observe(host) { stream=it==PreviewView.StreamState.STREAMING }
    }
    @OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    fun start() {
        val version=++epoch
        active=true
        if(plan!=2 && (sensor==null || !sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME))) {
            error="设备没有可用的方向传感器，请返回选择空间分格"
            return
        }
        val future=ProcessCameraProvider.getInstance(host)
        future.addListener({
            if(!active || version!=epoch) return@addListener
            try {
                val p=future.get()
                provider=p
                val feed=Preview.Builder().setTargetRotation(Surface.ROTATION_0)
                    .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3).build()
                feed.setSurfaceProvider(preview.surfaceProvider)
                val still=ImageCapture.Builder().setTargetRotation(Surface.ROTATION_0)
                    .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                val cam=p.bindToLifecycle(host,CameraSelector.DEFAULT_BACK_CAMERA,feed,still)
                camera=cam;capture=still
                val z=cam.cameraInfo.zoomState.value
                ratios=listOf(z?.minZoomRatio ?: 1f,1f,min(2f,z?.maxZoomRatio ?: 1f))
                val info=androidx.camera.camera2.interop.Camera2CameraInfo.from(cam.cameraInfo)
                val size=info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val focal=info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                if(size!=null && focal!=null && focal>0f) {
                    standard=Math.toDegrees(2*atan(min(size.width.toDouble(),size.height*4.0/3)/(2*focal)))
                    calibrated=standard in 20.0..128.0
                    if(!calibrated) standard=67.0
                }
                selectLens(lens)
                if(plan==2) track()
            } catch (_:Exception) { error="无法启动后置相机，请退出重试并检查相机权限" }
        },executor)
    }
    fun selectLens(index:Int) {
        val cam=camera ?: return
        if(busy || (shots.isNotEmpty() && index!=lens)) return
        ready=false
        val ratio=ratios[index]
        val operation=cam.cameraControl.setZoomRatio(ratio)
        val version=++epoch
        operation.addListener({
            if(version==epoch && active) try {
                operation.get()
                lens=index
                if(shots.isEmpty()) {
                    fov=(Math.toDegrees(2*atan(tan(Math.toRadians(standard)/2)/ratio))*100).roundToInt().coerceIn(1400,14000)/100.0
                    targets=guide(fov)
                }
                ready=true
                if(index!=1 && ratio==1f) error="当前设备将使用主摄补拍，建议换回原镜头设备"
            } catch (_:Exception) { error="镜头切换失败，请选择主摄重试" }
        },executor)
    }
    fun pause() {
        active=false;epoch++;ready=false;stream=false
        sensors.unregisterListener(this)
        tracking?.cancel();oldFrame=null;stableSince=0L
        camera=null;capture=null
        provider?.unbindAll();provider=null
        if(shots.isNotEmpty()) align=true
        measured=null
    }
    fun dispose() {
        pause()
        preview.previewStreamState.removeObservers(host)
        stitching?.cancel()
        if(shots.isEmpty() && !busy) dir.deleteRecursively()
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) {}
    override fun onSensorChanged(event:SensorEvent) {
        if(!active || plan==2 || progress>=0) return
        val a=FloatArray(9)
        SensorManager.getRotationMatrixFromVector(a,event.values)
        val world=DoubleArray(9) { i -> when(i/3) {
            0 -> a[i]; 1 -> a[i+3]; else -> -a[i-3]
        }.toDouble() }
        measured=world
        if(shots.isEmpty() && !busy) offset=-yawOf(world)
        val last=r
        r=multiply(pose(offset,0.0),world)
        val now=SystemClock.elapsedRealtime()
        if(!automatic || align || shots.isEmpty() || !ready || busy || now-lastShot<1000 || error.isNotEmpty()) {
            stableSince=0L;return
        }
        val index=nearest() ?: return
        val movement=abs(last[2]-r[2])+abs(last[5]-r[5])+abs(last[8]-r[8])
        if(targets[index].angle(r)>Math.toRadians(min(4.0,fov*.12)) || movement>.009) {
            stableSince=0L;return
        }
        if(stableTarget!=index || stableSince==0L) { stableSince=now;stableTarget=index }
        else if(now-stableSince>490) take()
    }
    private fun track() {
        tracking=host.lifecycleScope.launch {
            while(isActive) {
                delay(145)
                if(!stream || align || shots.isEmpty() || busy) { oldFrame=null;continue }
                val image=preview.bitmap ?: continue
                val small=Bitmap.createScaledBitmap(image,90,120,true)
                if(image!==small) image.recycle()
                val pixels=small.raster().pixels
                small.recycle()
                val prior=oldFrame
                oldFrame=pixels
                if(prior==null) continue
                val delta=withContext(Dispatchers.Default) { trackFrame(prior,pixels) } ?: continue
                val k=2*tan(Math.toRadians(fov)/2)/120
                val lat=pitchOf(r)
                r=pose(yawOf(r)+atan(delta.first*k)/max(.35,cos(lat)),
                    (lat+atan(delta.second*k)).coerceIn(-PI/2,PI/2))
            }
        }
    }
    fun calibrate() {
        if(align) {
            val first=shots.firstOrNull()?.r ?: return
            if(plan==2) r=first else {
                val sensorPose=measured ?: return
                offset=yawOf(first)-yawOf(sensorPose)
                r=multiply(pose(offset,0.0),sensorPose)
            }
            align=false
        } else if(plan==2) {
            next?.let { r=targets[it].r }
            oldFrame=null
        }
        stableSince=0L
    }
    fun take() {
        val still=capture ?: return
        if(!active || busy || !ready || align) return
        if(!stream || (plan!=2 && measured==null)) { error="相机或方向传感器还未就绪";return }
        if(shots.size>=800) { error="已达原片上限，请完成拼接";return }
        val rotation=r
        val id=nearest()?.takeIf { targets[it].angle(rotation)<=Math.toRadians(min(10.0,fov*.22)) }
        val old=shots
        val out=dir.resolve(SphereIO.original(old.size))
        val temp=dir.resolve("exposure.jpg")
        busy=true
        val request=ImageCapture.OutputFileOptions.Builder(temp).build()
        still.takePicture(request,executor,object:ImageCapture.OnImageSavedCallback {
            override fun onError(e:ImageCaptureException) {
                busy=false;error="拍摄失败，请检查空间并重试";temp.delete()
            }
            override fun onImageSaved(result:ImageCapture.OutputFileResults) {
                host.lifecycleScope.launch {
                    try {
                        val pair=withContext(Dispatchers.IO) {
                            val image=decode(temp,2048)
                            val w=image.width; val h=image.height
                            image.jpeg(out,92)
                            image.recycle()
                            val updated=old+Shot(out,w,h,fov,rotation,id)
                            persist(updated)
                            updated to decode(out,192)
                        }
                        frozen.add(pair.second);shots=pair.first
                        if(!active) align=true
                    } catch (_:Exception) { error="原片保存失败，请检查存储空间" }
                    finally { temp.delete();busy=false;lastShot=SystemClock.elapsedRealtime();stableSince=0L }
                }
            }
        })
    }
    fun persist(list:List<Shot>) {
        if(list.isEmpty()) { dir.resolve(SphereIO.META).delete();return }
        dir.writeMeta(SphereIO.capture(plan,lens,fov,calibrated,list,width,emptyList())
            .put("name","全景草稿 · "+plans[plan]))
    }
    fun undo() {
        if(busy || shots.isEmpty()) return
        val old=shots
        val reduced=old.dropLast(1)
        busy=true;automatic=false
        host.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { persist(reduced);old.last().file.delete() }
                frozen.removeAt(frozen.lastIndex)
                shots=reduced
                if(shots.isEmpty()) { align=false;r=pose(0.0,0.0) }
            } catch (_:Exception) { error="撤销失败" }
            finally { busy=false }
        }
    }
    fun finish() {
        if(busy || shots.size<3) return
        busy=true;automatic=false;progress=0
        val list=shots
        val size=width
        stitching=host.lifecycleScope.launch {
            try {
                val project=withContext(Dispatchers.Default) {
                    val task=coroutineContext
                    lib.stitch(plan,lens,fov,calibrated,list,size) { n ->
                        task.ensureActive()
                        executor.execute { if(busy) progress=n }
                    }
                }
                withContext(Dispatchers.IO) { dir.deleteRecursively() }
                saved(project)
            } catch (_:CancellationException) {
                error="拼接已取消，原片保留"
            } catch (_:OutOfMemoryError) { error="内存不足，请选用较小的输出尺寸" }
            catch (e:Exception) { error=e.message ?: "拼接失败，草稿已保留" }
            finally { progress=-1;busy=false }
        }
    }
    fun cancel() { stitching?.cancel() }
}

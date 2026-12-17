package com.littlekenzy.lumencam.designsystem.glass

import android.content.Context
import android.hardware.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.littlekenzy.lumencam.domain.model.*
import org.json.JSONObject

enum class Zone(val title:String) {
    ALL("全局"), TL("左上角"), TR("右上角"), BL("左下角"), BR("右下角"),
    ZOOM("变焦栏"), MODE("模式栏"), SHUTTER("快门"), PANEL("功能面板"), ITEM("面板按钮"),
    SETTINGS("设置"), EDIT("相册编辑")
}
typealias Scheme = Map<Zone, GlassTune>
fun Scheme.forZone(z:Zone) = this[z] ?: this[Zone.ALL]

fun Scheme.encode():String {
    val areas = JSONObject()
    for ((zone,t) in this) {
        val v = JSONObject().put("start",t.start).put("end",t.end)
        Dial.entries.forEach { v.put(it.name,t[it]) }
        areas.put(zone.name,v)
    }
    return JSONObject().put("lucidaGlass",1).put("zones",areas).toString()
}
fun decodeGlass(json:String):Scheme {
    val root = JSONObject(json)
    require(root.getInt("lucidaGlass")==1)
    val zones = root.getJSONObject("zones")
    return zones.keys().asSequence().associate { key ->
        val v=zones.getJSONObject(key)
        fun color(k:String)=v.getInt(k).also { require(it in 0..0xffffff) }
        Zone.valueOf(key) to GlassTune(Dial.entries.associateWith { d ->
            v.getInt(d.name).also { require(it in d.low..d.high) }
        },color("start"),color("end"))
    }
}

@Stable
class GlassBook(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("glassStudio1",0)
    private fun load(key:String):Scheme = runCatching { decodeGlass(prefs.getString(key,null)!!) }.getOrDefault(emptyMap())
    var day by mutableStateOf(load("day"))
    var night by mutableStateOf(load("night"))
    var editing by mutableStateOf(false)
    var dark by mutableStateOf(false)
    var zone by mutableStateOf(Zone.ALL)
    var draft by mutableStateOf<Scheme>(emptyMap())
    var names by mutableStateOf(prefs.all.keys.filter { it.startsWith("save.") }.map { it.drop(5) }.sorted())
    fun open(isDark:Boolean) {
        dark=isDark
        zone=Zone.ALL
        draft=if(dark) night else day
        editing=true
    }
    fun applyDraft() {
        if(dark) night=draft else day=draft
        prefs.edit().putString(if(dark) "night" else "day",draft.encode()).apply()
        editing=false
    }
    fun save(name:String) {
        prefs.edit().putString("save."+name,draft.encode()).apply()
        names=(names+name).distinct().sorted()
    }
    fun recall(name:String) { draft=load("save."+name) }
    fun remove(name:String) {
        prefs.edit().remove("save."+name).apply()
        names=names-name
    }
}
val LocalBook=staticCompositionLocalOf<GlassBook> { error("缺少玻璃配置") }
val LocalScheme=compositionLocalOf<Scheme> { emptyMap() }
val LocalZone=compositionLocalOf { Zone.ALL }
val LocalTilt=staticCompositionLocalOf<State<Float>> { mutableStateOf(0f) }
@Composable fun glassTune()=LocalScheme.current.forZone(LocalZone.current) ?: GlassTune()
@Composable fun GlassArea(zone:Zone, content:@Composable ()->Unit) {
    CompositionLocalProvider(LocalZone provides zone,content=content)
}
@Composable fun GlassHost(isDark:Boolean,content:@Composable ()->Unit) {
    val context=LocalContext.current
    val book=remember { GlassBook(context) }
    val scheme=if(book.editing) book.draft else if(isDark) book.night else book.day
    val tilt=remember { mutableFloatStateOf(0f) }
    if(scheme.values.any { it[Dial.GYRO]==1 } && !rememberReduceMotion()) {
        DisposableEffect(context) {
            val sm=context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor=sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val listener=object:SensorEventListener {
                val matrix=FloatArray(9)
                val angles=FloatArray(3)
                override fun onSensorChanged(event:SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(matrix,event.values)
                    SensorManager.getOrientation(matrix,angles)
                    tilt.floatValue=angles[2]
                }
                override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) {}
            }
            val activity=context as? android.app.Activity
            val app=activity?.application
            fun start() { if(sensor!=null) sm.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_UI) }
            val callbacks=object: android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(a:android.app.Activity) { if(a===activity) start() }
                override fun onActivityPaused(a:android.app.Activity) { if(a===activity) sm.unregisterListener(listener) }
                override fun onActivityStarted(a:android.app.Activity) {}
                override fun onActivityStopped(a:android.app.Activity) {}
                override fun onActivityDestroyed(a:android.app.Activity) {}
                override fun onActivityCreated(a:android.app.Activity,b:android.os.Bundle?) {}
                override fun onActivitySaveInstanceState(a:android.app.Activity,b:android.os.Bundle) {}
            }
            app?.registerActivityLifecycleCallbacks(callbacks)
            start()
            onDispose { app?.unregisterActivityLifecycleCallbacks(callbacks);sm.unregisterListener(listener);tilt.floatValue=0f }
        }
    }
    CompositionLocalProvider(LocalBook provides book,LocalScheme provides scheme,LocalTilt provides tilt,content=content)
}

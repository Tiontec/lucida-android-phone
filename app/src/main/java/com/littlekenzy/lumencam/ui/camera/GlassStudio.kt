package com.littlekenzy.lumencam.ui.camera

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.designsystem.glass.*
import com.littlekenzy.lumencam.domain.model.*
import com.littlekenzy.lumencam.domain.model.Dial.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private fun preset(vararg pairs:Pair<Dial,Int>)=GlassTune(mapOf(*pairs))
private val looks=linkedMapOf(
    "原版经典" to GlassTune(),
    "高清水晶" to preset(CLEAR to 94,BEND to 129,SPLIT to 15,SHINE to 124),
    "苹果液态" to preset(CLEAR to 81,BLUR to 12,BEND to 115,SPRING to 138,FLOW to 26,AUTO to 1),
    "钻石玻璃" to preset(CLEAR to 86,BEND to 174,SPLIT to 84,SHINE to 151,WIDTH to 134),
    "磨砂玻璃" to preset(CLEAR to 33,BLUR to 80,BEND to 45,SPLIT to 5),
    "极简透明" to preset(CLEAR to 100,BEND to 12,SHINE to 50,SPLIT to 0,SHADOW to 12)
)
private val gold=Color(0xFFFFD65C)

@Composable private fun Strip(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}
@Composable private fun Pick(label:String,active:Boolean=false,action:()->Unit) {
    Surface(onClick=action,shape=RoundedCornerShape(16.dp),color=if(active) gold else Color(0xff303238)) {
        Text(label,Modifier.padding(horizontal=12.dp,vertical=8.dp),color=if(active) Color.Black else Color.White,fontSize=13.sp)
    }
}
@Composable private fun Hex(label:String,value:Int,change:(Int)->Unit) {
    var hex by remember(value){mutableStateOf("%06X".format(value))}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(Color(0xff000000.toInt() or value),RoundedCornerShape(8.dp)))
        OutlinedTextField(hex,{ input ->
            hex=input.filter { it.digitToIntOrNull(16)!=null }.take(6)
            if(hex.length==6) change(hex.toInt(16))
        },label={Text(label+" · 6 位色值")},singleLine=true,modifier=Modifier.weight(1f).padding(6.dp))
    }
}

@Composable
internal fun GlassStudio(book:GlassBook) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var page by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    val z=book.zone
    val tune=book.draft.forZone(z) ?: GlassTune()
    fun change(t:GlassTune) { book.draft=book.draft+(z to t) }
    fun notifyUser(msg:String) { Toast.makeText(context,msg,Toast.LENGTH_SHORT).show() }
    val output=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri!=null) scope.launch {
            val data=book.draft.encode()
            val success=withContext(Dispatchers.IO) { runCatching {
                requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(data) }
            }.isSuccess }
            notifyUser(if(success) "已导出当前主题方案" else "未能写入，请选择其他位置")
        }
    }
    val input=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            val scheme=withContext(Dispatchers.IO) { runCatching {
                requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                    val text=StringBuilder()
                    val buf=CharArray(2048)
                    while(true) {
                        val n=reader.read(buf)
                        if(n<0) break
                        require(text.length+n<=65536)
                        text.append(buf,0,n)
                    }
                    decodeGlass(text.toString())
                }
            }.getOrNull() }
            if(scheme!=null) { book.draft=scheme; notifyUser("已预览导入方案，点应用生效") }
            else notifyUser("无效的玻璃方案，请选择导出的 JSON 文件")
        }
    }
    BackHandler { book.editing=false }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },indication=null) {}.safeDrawingPadding()) {
        GlassArea(z) {
            Box(Modifier.align(Alignment.TopCenter).padding(top=58.dp)
                .liquidTouchStretch().liquidGlass(RoundedCornerShape(26.dp),overGpuGlass=true,layerOffset=8)
                .padding(horizontal=28.dp,vertical=14.dp)) {
                Text(z.title+" · 按住试触",color=Color.White,style=MaterialTheme.typography.titleMedium.copy(
                    shadow=androidx.compose.ui.graphics.Shadow(Color.Black,blurRadius=5f)))
            }
        }
        Surface(modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.63f),
            shape=RoundedCornerShape(topStart=26.dp,topEnd=26.dp),color=Color(0xF916171B),contentColor=Color.White) {
            Column(Modifier.padding(horizontal=14.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                    Pick("取消"){ book.editing=false }
                    Text(if(book.dark) "液态玻璃 · 深色" else "液态玻璃 · 浅色",fontSize=16.sp)
                    Pick("应用",true){ book.applyDraft(); notifyUser("已应用到所选主题") }
                }
                Strip { Zone.entries.forEach { area -> Pick(area.title+(if(area in book.draft) " •" else ""),area==z){book.zone=area} } }
                Strip { listOf("风格","材质","光影","动效","我的方案").forEachIndexed { i,label -> Pick(label,page==i){page=i} } }
                key(page,z) {
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(page==0) {
                            Text("主题独立保存。切换前请先应用或保存草稿。",fontSize=12.sp,color=Color.LightGray)
                            Strip {
                                Pick("浅色",!book.dark){ if(book.dark) book.open(false) }
                                Pick("深色",book.dark){ if(!book.dark) book.open(true) }
                                if(z!=Zone.ALL) Pick("跟随全局",z !in book.draft){ book.draft=book.draft-z }
                            }
                            Text("预设 · "+z.title,color=gold)
                            looks.entries.chunked(2).forEach { row ->
                                Strip { row.forEach { (label,t) -> Pick(label,t==tune){ change(t) } } }
                            }
                            Pick("自定义材质",looks.values.none { it==tune }){ page=1 }
                            Pick("本主题全部恢复原版"){book.draft=mapOf(Zone.ALL to GlassTune());book.zone=Zone.ALL}
                            Text("圆点表示独立设置。全局修改不覆盖独立区域。上方样片使用实时取景，设置页没有相机背景，照片折射需要 Android 13 及以上。",fontSize=13.sp)
                        } else if(page==4) {
                            Strip {
                                Pick("导入 JSON"){input.launch(arrayOf("application/json","text/plain","application/octet-stream"))}
                                Pick("导出 JSON"){output.launch("Lucida-Glass.json")}
                            }
                            OutlinedTextField(name,{name=it.take(24)},singleLine=true,label={Text("方案名称")},modifier=Modifier.fillMaxWidth())
                            Pick(if(name.trim() in book.names) "覆盖同名方案" else "保存当前主题方案"){
                                if(name.isBlank()) notifyUser("请填写方案名称") else { book.save(name.trim());name="";notifyUser("已保存") }
                            }
                            book.names.forEach { keyName ->
                                Strip { Pick("载入 · "+keyName){ book.recall(keyName);page=0 };Pick("删除"){book.remove(keyName)} }
                            }
                        } else {
                            val controls=when(page) {
                                1 -> listOf(CLEAR,BLUR,BEND,EDGE,SPLIT,SAT,LIGHT,CONTRAST,TINT)
                                2 -> listOf(SHINE,WIDTH,ANGLE,FLOW,SHADOW,AUTO,GYRO)
                                else -> listOf(PRESS,SPRING,SPEED,PULL,MOTION,VIBE)
                            }
                            for(d in controls) {
                                if(d==MOTION) {
                                    Text("功能面板展开与收起")
                                    Strip { listOf("滑动","淡入淡出","关闭").forEachIndexed { i,l -> Pick(l,tune[d]==i){change(tune.set(d,i))} } }
                                } else if(d.high==1) {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text(d.title,Modifier.weight(1f))
                                        Switch(tune[d]==1,{change(tune.set(d,if(it) 1 else 0))})
                                    }
                                } else {
                                    Row { Text(d.title,Modifier.weight(1f));Text(tune[d].toString()+d.unit,color=gold) }
                                    Slider(tune[d].toFloat(),{change(tune.set(d,it.roundToInt()))},valueRange=d.low.toFloat()..d.high.toFloat(),
                                        colors=SliderDefaults.colors(thumbColor=gold,activeTrackColor=gold))
                                }
                            }
                            if(page==1) {
                                Text("提高渐变浓度后可见。两端相同即为纯色。")
                                Hex("起始色",tune.start){change(tune.copy(start=it))}
                                Hex("结束色",tune.end){change(tune.copy(end=it))}
                            }
                            if(page==2) Text("明暗适应会压低过亮背景。倾斜高光依赖设备传感器。")
                            if(page==3) Text("触觉分为关闭及三档系统反馈，受手机设置限制。面板过渡请在全局或功能面板中设置。")
                            Pick("重置本组"){ change(controls.fold(tune){ t,d -> t.set(d,d.initial) }) }
                        }
                    }
                }
            }
        }
    }
}

package com.littlekenzy.lumencam.ui.panorama

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import com.littlekenzy.lumencam.designsystem.theme.LumenTheme
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

class PanoramaActivity : ComponentActivity() {
    private val library by lazy { SphereLibrary(applicationContext) }
    private var projects by mutableStateOf<List<Project>>(emptyList())
    private var current by mutableStateOf<Project?>(null)
    private var capture by mutableStateOf<PanoSession?>(null)
    private var busy by mutableStateOf("")
    private var message by mutableStateOf("")
    private var menu by mutableStateOf("")
    private var item by mutableStateOf<Project?>(null)
    private var output by mutableStateOf("sphere")
    private val create=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val selected=item
        if(uri!=null && selected!=null) export(selected,uri)
    }
    private val jpeg=registerForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        val selected=item
        if(uri!=null && selected!=null) export(selected,uri)
    }
    private val open=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) load(uri)
    }
    private val album=registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) load(uri)
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            item=it.getString("export")?.let { key ->
                runCatching { library.list().first { p -> p.dir.name==key } }.getOrNull()
            }
            output=it.getString("type") ?: "sphere"
        }
        setContent {
            LumenTheme(darkTheme=true) {
                Box(Modifier.fillMaxSize().background(Color(0xff0b0c10)).safeDrawingPadding()) {
                    val session=capture
                    val project=current
                    when {
                        session!=null -> CapturePanel(session){ capture=null;refresh() }
                        project!=null -> ViewPanorama(project)
                        else -> LibraryList()
                    }
                    if(menu.isNotBlank()) Menu()
                    if(busy.isNotBlank()) {
                        BackHandler { }
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.82f)).clickable { },
                            contentAlignment=Alignment.Center) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color=sun)
                                Text(busy,Modifier.padding(14.dp),color=Color.White)
                            }
                        }
                    }
                    if(message.isNotBlank()) AlertDialog(onDismissRequest={ message="" },
                        title={Text("360° 全景")}, text={Text(message)},
                        confirmButton={TextButton(onClick={message=""}){Text("知道了")}})
                }
            }
        }
        refresh()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        outState.putString("export",item?.dir?.name)
        outState.putString("type",output)
        super.onSaveInstanceState(outState)
    }
    private fun refresh() {
        lifecycleScope.launch { projects=withContext(Dispatchers.IO) { library.list() } }
    }
    private fun <T> runTask(title:String,task:()->T,done:(T)->Unit) {
        if(busy.isNotEmpty()) return
        menu="";busy=title
        lifecycleScope.launch {
            try { done(withContext(Dispatchers.IO) { task() }) }
            catch(e:CancellationException) { throw e }
            catch(_:OutOfMemoryError) { message="可用内存不足，请选择较小的全景图" }
            catch(e:Exception) { message="操作未完成，请检查文件、权限与存储空间。\n"+e.message.orEmpty().take(150) }
            finally { busy="";refresh() }
        }
    }
    private fun load(uri:android.net.Uri) {
        runTask("正在校验并导入…",{library.load(uri)}) { current=it }
    }
    private fun export(p:Project,uri:android.net.Uri) {
        val kind=output
        runTask("正在导出…",{library.export(p,kind,uri)}) {
            Toast.makeText(this,"已保存到所选位置",Toast.LENGTH_SHORT).show()
        }
    }
    private fun safeName(p:Project)=p.name.map { if(it.isLetterOrDigit() || it=='-' || it=='_') it else '_' }
        .joinToString("").take(60).ifEmpty { "Lucida" }
    private fun saveAs(p:Project,format:String) {
        menu="";item=p;output=format
        if(format=="sphere") create.launch(safeName(p)+".sphere")
        else jpeg.launch(safeName(p)+(if(format=="planet") "-小行星" else "")+".jpg")
    }
    private fun share(p:Project) {
        runTask("正在准备分享…",{
            val root=cacheDir.resolve("sphere-share")
            root.listFiles()?.filter { it.lastModified()<System.currentTimeMillis()-86400000L }?.forEach { it.deleteRecursively() }
            val folder=root.resolve(UUID.randomUUID().toString()).apply { mkdirs() }
            val file=folder.resolve(safeName(p)+".sphere")
            file.outputStream().use { SphereIO.pack(p.dir,it) }
            FileProvider.getUriForFile(this,packageName+".fileprovider",file)
        }) { uri ->
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type="application/octet-stream";putExtra(Intent.EXTRA_STREAM,uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },"分享全景"))
        }
    }
    private fun begin(plan:Int,previous:Project?=null) {
        runTask("准备全景拍摄…",{
            val frames=previous?.frames().orEmpty()
            val dir=if(previous?.draft==true) previous.dir else library.newDraft()
            val shots=if(previous?.draft==true) frames else frames.mapIndexed { i,shot ->
                shot.copy(file=shot.file.copyTo(dir.resolve(SphereIO.original(i))))
            }
            val thumbs=shots.map { decode(it.file,192) }.toMutableList()
            Triple(dir,shots,thumbs)
        }) { (dir,shots,thumbs) ->
            val st=previous?.meta?.optJSONObject("stitch")
            val selected=if(st==null) plan else if(st.optString("method")=="visual-grid") 2
                else st.optInt("plan",1).coerceIn(0,1)
            val session=PanoSession(this,library,selected,dir,shots,thumbs,
                st?.optInt("lens",1)?.coerceIn(0,2) ?: 1,st?.optDouble("fovLong",67.0) ?: 67.0) {
                capture=null;current=it;refresh()
            }
            current=null;capture=session
        }
    }
    private fun show(p:Project,action:String) { item=p; menu=action }
    @Composable private fun LibraryList() {
        Column(Modifier.fillMaxSize().padding(horizontal=15.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                PanoButton("返回"){ finish() }
                Text("360° 全景",fontSize=21.sp,color=Color.White)
                Text(projects.size.toString()+" 项",color=Color.LightGray)
            }
            Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                PanoButton("拍摄全景",true){menu="plan"}
                PanoButton("导入球形全景"){menu="import"}
            }
            Text("仅保存在本机。换设备或卸载前，请先导出 .sphere 文件。",fontSize=13.sp,
                color=Color.LightGray,modifier=Modifier.padding(vertical=10.dp))
            if(projects.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                Text("还没有全景\n可以从 iOS 澄影导入 .sphere 或 2:1 全景图",color=Color.LightGray)
            }
            LazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                items(projects,key={it.dir.name}) { p ->
                    Surface(shape=RoundedCornerShape(21.dp),color=Color(0xff1e2026)) {
                        Column {
                            AsyncImage(model=if(p.draft) p.dir.resolve(SphereIO.original(0)) else p.dir.resolve(SphereIO.THUMB),
                                contentDescription=p.name,contentScale=ContentScale.Crop,
                                modifier=Modifier.fillMaxWidth().aspectRatio(2f).clickable { if(p.draft) begin(1,p) else current=p })
                            Row(Modifier.padding(horizontal=12.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name,color=Color.White,maxLines=1)
                                    Text(if(p.draft) "已拍 "+p.count+" 张 · 点图续拍" else info(p),
                                        color=Color.LightGray,fontSize=12.sp)
                                }
                                PanoButton("更多"){show(p,"manage")}
                            }
                        }
                    }
                }
            }
        }
    }
    private fun info(p:Project):String {
        val m=p.meta
        return m.optInt("width").toString()+" × "+m.optInt("height")+
            (if(p.count>0) " · "+p.count+" 张原片" else "")+
            (if(m.has("coverage")) " · 覆盖 "+(m.optDouble("coverage",0.0).coerceIn(0.0,1.0)*100).roundToInt()+"%" else "")
    }
    @Composable private fun ViewPanorama(p:Project) {
        BackHandler { current=null }
        val viewer=remember(p.dir) { SphereViewer(this,p.photo){ message=it } }
        androidx.lifecycle.compose.LifecycleResumeEffect(viewer) {
            viewer.onResume()
            onPauseOrDispose { viewer.onPause() }
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory={viewer},modifier=Modifier.fillMaxSize())
            Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                PanoButton("返回"){ current=null }
                Text(p.name,Modifier.weight(1f).padding(10.dp),color=Color.White,maxLines=1)
                PanoButton("更多"){show(p,"manage")}
            }
            Column(Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha=.52f))
                .fillMaxWidth().padding(14.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(info(p),color=Color.White,fontSize=13.sp)
                Text("拖动环视 · 双指缩放 · 双击复位",color=Color.LightGray,fontSize=12.sp)
                Row(Modifier.padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    PanoButton("复位"){viewer.reset()}
                    PanoButton("导出",true){show(p,"export")}
                    PanoButton("分享"){share(p)}
                }
            }
        }
    }
    @Composable private fun Menu() {
        val p=item
        var input by remember(p,menu){ mutableStateOf(p?.name.orEmpty()) }
        AlertDialog(onDismissRequest={menu=""},title={Text(when(menu){
            "plan" -> "选择全景拍摄方案"
            "import" -> "导入球形全景"
            "delete" -> "删除本机全景？"
            "rename" -> "重命名"
            "export" -> "导出全景"
            else -> p?.name.orEmpty()
        })},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                when(menu) {
                    "plan" -> {
                        Text("前两种需要方向传感器。第三种通过画面位移估算方向，纹理不足时对准实景后点定位。")
                        plans.forEachIndexed { i,label -> PanoButton((i+1).toString()+"  "+label){begin(i)} }
                    }
                    "import" -> {
                        PanoButton("从文件选择 .sphere 或全景图片"){menu="";open.launch(arrayOf("*/*"))}
                        PanoButton("从相册选择 2:1 全景图片"){menu="";album.launch("image/*")}
                    }
                    "manage" -> if(p!=null) {
                        if(p.count>0) PanoButton(if(p.draft) "继续拍摄" else "补拍或重新拼接为新全景"){ begin(1,p) }
                        if(!p.draft) {
                            PanoButton("重命名"){menu="rename"}
                            PanoButton("导出"){menu="export"}
                            PanoButton("分享 .sphere"){share(p)}
                        }
                        PanoButton("删除"){menu="delete"}
                    }
                    "rename" -> if(p!=null) {
                        OutlinedTextField(input,{input=it.take(60)},singleLine=true)
                        PanoButton("保存",true,input.isNotBlank()){
                            val updated=JSONObject(p.meta.toString()).put("name",input.trim()).put("modified",SphereIO.iso())
                            runTask("正在保存…",{p.dir.writeMeta(updated)}) { if(current!=null) current=Project(p.dir,updated) }
                        }
                    }
                    "export" -> if(p!=null) {
                        Text("与 iOS 澄影互通请选 .sphere。完整文件包含原始照片，分享前请确认内容。")
                        PanoButton("完整 .sphere 文件",true){saveAs(p,"sphere")}
                        PanoButton("全景 JPG · GPano"){saveAs(p,"jpg")}
                        PanoButton("小行星 JPG"){saveAs(p,"planet")}
                    }
                    "delete" -> if(p!=null) {
                        Text("本机原片和草稿会一起删除，已导出到其他位置的文件不受影响。")
                        PanoButton("确认删除"){runTask("正在删除…",{check(p.dir.deleteRecursively())}){ current=null;item=null }}
                    }
                }
            }
        },confirmButton={TextButton(onClick={ menu="" }){Text("取消")}})
    }
}

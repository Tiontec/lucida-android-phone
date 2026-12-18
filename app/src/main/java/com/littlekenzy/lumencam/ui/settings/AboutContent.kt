package com.littlekenzy.lumencam.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.littlekenzy.lumencam.BuildConfig
import com.littlekenzy.lumencam.R
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import kotlin.math.*
import kotlin.random.Random

private val gold = Color(0xffffd67c)
private val frost = RoundedCornerShape(25.dp)
private const val project = "https://github.com/Tiontec/lucida-android-phone"

@Composable
internal fun AboutContent() {
    val context = LocalContext.current
    var taps by remember { mutableIntStateOf(0) }
    var last by remember { mutableLongStateOf(0L) }
    var egg by remember { mutableStateOf(false) }
    fun open(link: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
            .onFailure { android.widget.Toast.makeText(context,"没有可用的浏览器",android.widget.Toast.LENGTH_SHORT).show() }
    }
    Box(Modifier.fillMaxWidth().clip(frost).background(Color(0xff101935))) {
        NightSky(Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().liquidGlass(frost)
            .background(Brush.verticalGradient(listOf(Color(0x24091838),Color(0x7e08132b))))
            .padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("L U C I D A    /    A N D R O I D", fontSize = 10.sp, color = Color(0xffd3e5ff))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.border(1.dp, Brush.linearGradient(listOf(gold.copy(.82f), Color.White.copy(.1f),Color.Cyan.copy(.4f))),
                CircleShape).padding(7.dp)) {
                Image(painterResource(R.drawable.about_logo), "澄影相机标志", Modifier.size(74.dp)
                    .clip(RoundedCornerShape(18.dp)).clickable {
                        val now = SystemClock.uptimeMillis()
                        taps = if (now-last < 950) taps + 1 else 1
                        last = now
                        if (taps == 5) { taps = 0; egg = true }
                    })
            }
            Spacer(Modifier.height(10.dp))
            Text("澄影相机", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = 2.sp)
            Text("把今天的光，留给以后的你。", color = Color(0xffe4edff), fontSize = 12.sp)
            Spacer(Modifier.height(13.dp))
            Text("版本 ${BuildConfig.VERSION_NAME}   ·   构建 ${BuildConfig.VERSION_CODE}", color = gold, fontSize = 12.sp,
                modifier = Modifier.clip(CircleShape).background(Color(0xaa0a1220)).padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
    Column(Modifier.fillMaxWidth().liquidGlass(frost).background(
        Brush.linearGradient(listOf(Color(0xe125344a),Color(0xef121928))))) {
        AboutRow(Icons.Rounded.AutoAwesome, "这次更新了什么", context.getString(R.string.installed_changes))
        AboutRow(Icons.Rounded.PhotoCamera, "拍摄与全景", "点取景器左上角切换分辨率、帧率与照片格式。点功能面板打开前后双摄或 360° 全景。\n\n全景支持三种定位方式。将作品导出为 .sphere 文件，即可与 iOS 澄影互传。卸载前请先导出作品。")
        AboutRow(Icons.Rounded.Tune, "相册与调色", "点相册标题按月份浏览，双指开合改变网格密度。点照片信息可查看拍摄参数。长按实况照片播放，点魔法橡皮擦移除多余物体。\n\n在功能面板的 LUT 工坊管理和分享调色预设。")
        AboutRow(Icons.Rounded.Info, "开源致谢", "基于 LumenCam 开发。感谢液态玻璃着色器作者 ektogamat、波浪动效作者 Jakub Antalik，以及 Compose、CameraX、MediaPipe 等开源项目。")
    }
    Column(Modifier.fillMaxWidth().liquidGlass(frost).background(Color(0xe51a2639))) {
        AboutRow(Icons.Rounded.Download, "发行版与更新说明") { open("$project/releases/latest") }
        AboutRow(Icons.Rounded.Code, "查看工程源码") { open("$project/tree/android-${BuildConfig.VERSION_NAME}") }
        AboutRow(Icons.Rounded.Share, "分享澄影相机") {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "澄影相机 Android ${BuildConfig.VERSION_NAME}\n$project/releases/latest")
            }
            context.startActivity(Intent.createChooser(share,"分享澄影相机"))
        }
    }
    if (egg) StarFinder { egg = false }
}

@Composable
private fun AboutRow(icon: ImageVector, title: String, details: String? = null, action: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { if (action != null) action() else open = !open }
        .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = gold)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Icon(when { action != null -> Icons.Rounded.OpenInNew; open -> Icons.Rounded.ExpandLess
            else -> Icons.Rounded.ExpandMore }, null, Modifier.size(18.dp), tint = Color.White.copy(.68f))
    }
    AnimatedVisibility(open) {
        Text(details.orEmpty(), color = Color(0xffd3deef), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp))
    }
}

@Composable
private fun NightSky(modifier: Modifier, focus: Offset = Offset(.5f,.5f)) {
    val stars = remember {
        val dice = Random(406)
        List(148) { Triple(dice.nextFloat(),dice.nextFloat() * .84f, .15f + dice.nextFloat() * .8f) }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xff080e25),Color(0xff193566),Color(0xff798ca9))))
        drawRect(Brush.radialGradient(listOf(Color(0x7049d3ed), Color.Transparent),
            Offset(.20f*w,.56f*h), w*.57f))
        drawRect(Brush.radialGradient(listOf(Color(0x80a386e8), Color.Transparent),
            Offset(.92f*w,.37f*h), w*.55f))
        for ((x,y,t) in stars) {
            val at = Offset(w * (x + (.5f-focus.x)*.05f*t),h * (y + (.5f-focus.y)*.05f*t))
            drawCircle(Color.White, (.25f + t*.78f).dp.toPx(), at, alpha = t)
            if (t > .88f) drawCircle(Color(0xffb3e7ff), 3.dp.toPx(), at, alpha = .16f)
        }
        for (layer in 0..2) {
            val ridge = Path().apply {
                moveTo(0f,h)
                for (i in 0..80) {
                    val x = i / 80f
                    lineTo(w*x,h*(.78f+.068f*layer+.059f*sin(8*x+layer)+.033f*cos(21*x+layer*4)+.012f*sin(83*x)))
                }
                lineTo(w,h); close()
            }
            drawPath(ridge, when(layer) {0 -> Color(0xff354b73); 1 -> Color(0xff1a2d50); else -> Color(0xff0c172e)})
        }
    }
}

@Composable
private fun StarFinder(close: () -> Unit) {
    var focus by remember { mutableStateOf(Offset(.5f,.42f)) }
    var caught by remember { mutableIntStateOf(0) }
    val points = remember { listOf(Offset(.17f,.28f),Offset(.35f,.49f),Offset(.54f,.36f),
        Offset(.71f,.57f),Offset(.83f,.22f)) }
    val all = caught == 31
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(16.dp).widthIn(max = 440.dp).fillMaxWidth().clip(frost).background(Color(0xff0a1223)),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (all) "你拍下了一整片星空" else "拾光  ·  ${Integer.bitCount(caught)} / 5",
                color = gold, fontSize = 18.sp, modifier = Modifier.padding(14.dp))
            Box(Modifier.weight(1f, fill = false).aspectRatio(1.12f).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun move(p: Offset) {
                        focus = Offset((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f))
                        points.forEachIndexed { index, target ->
                            if ((target-focus).getDistance() < .085f) caught = caught or (1 shl index)
                        }
                    }
                    move(down.position)
                    do {
                        val event = awaitPointerEvent()
                        event.changes.firstOrNull()?.let { move(it.position); it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }) {
                NightSky(Modifier.matchParentSize(),focus)
                Canvas(Modifier.matchParentSize()) {
                    fun at(p: Offset) = Offset(p.x*size.width,p.y*size.height)
                    points.forEachIndexed { i, p ->
                        val found = (caught and (1 shl i)) != 0
                        if (all && i > 0) drawLine(gold.copy(.65f), at(points[i-1]),at(p),1.dp.toPx())
                        val r = if (found) 9.dp.toPx() else 5.dp.toPx()
                        val c = if (found) gold else Color.White
                        drawCircle(c.copy(.18f),r*1.8f,at(p))
                        drawLine(c, at(p)-Offset(r,0f),at(p)+Offset(r,0f),2.dp.toPx())
                        drawLine(c, at(p)-Offset(0f,r),at(p)+Offset(0f,r),2.dp.toPx())
                    }
                    if (!all) drawCircle(gold,22.dp.toPx(),at(focus),style=Stroke(1.5.dp.toPx()))
                }
            }
            Text(if (all) "愿你每次按下快门，都有想留住的瞬间。" else "轻点或拖动取景圈，收集五颗星",
                color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            Row {
                TextButton(onClick = { caught = 0; focus = Offset(.5f,.42f) }) { Text("再玩一次",color = gold) }
                TextButton(onClick = close) { Text("返回",color = Color.White) }
            }
        }
    }
}

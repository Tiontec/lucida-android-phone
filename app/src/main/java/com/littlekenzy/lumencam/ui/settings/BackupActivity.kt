package com.littlekenzy.lumencam.ui.settings

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.littlekenzy.lumencam.designsystem.glass.decodeGlass
import com.littlekenzy.lumencam.designsystem.theme.LumenTheme
import com.littlekenzy.lumencam.domain.model.SettingsJsonCodec
import com.littlekenzy.lumencam.domain.repository.SettingsRepository
import com.littlekenzy.lumencam.feature.lutstudio.data.LutStudioRepository
import com.littlekenzy.lumencam.feature.lutstudio.domain.ImportLutUseCase
import com.littlekenzy.lumencam.feature.lutstudio.domain.ParseLutUseCase
import com.littlekenzy.lumencam.feature.lutstudio.domain.StoredLutItem
import com.littlekenzy.lumencam.ui.panorama.Project
import com.littlekenzy.lumencam.ui.panorama.SphereIO
import com.littlekenzy.lumencam.ui.panorama.SphereLibrary
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/**
 * 备份与迁移。备份包是标准 ZIP（文件名 UTF-8）：manifest.json、android/settings.json、android/glass.json、
 * luts/名称.cube、panos/名称.sphere（含原片）。luts 和 panos 两个目录与苹果端一致，可以互导。
 */
@AndroidEntryPoint
class BackupActivity : ComponentActivity() {
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject lateinit var lutRepo: LutStudioRepository
    @Inject lateinit var parseLut: ParseLutUseCase
    @Inject lateinit var importLut: ImportLutUseCase

    private var luts by mutableStateOf<List<StoredLutItem>>(emptyList())
    private var panos by mutableStateOf<List<Project>>(emptyList())
    private var picked by mutableStateOf<Set<String>>(emptySet())
    private var withSettings by mutableStateOf(true)
    private var incoming by mutableStateOf<List<String>?>(null)
    private var chosen by mutableStateOf<Set<String>>(emptySet())
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf("")

    private val archive: File get() = File(cacheDir, "backup-in.zip")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LumenTheme(darkTheme = true) { Screen() } }
        reload()
    }

    private fun reload() = lifecycleScope.launch {
        luts = lutRepo.luts.first()
        panos = withContext(Dispatchers.IO) { SphereLibrary(this@BackupActivity).list().filterNot { it.draft } }
        picked = (luts.map { "lut:" + it.id } + panos.map { "pano:" + it.dir.name }).toSet()
    }

    private fun safe(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().take(60).ifBlank { "未命名" }

    private fun unique(folder: String, name: String, ext: String, used: MutableSet<String>): String {
        var path = "$folder/${safe(name)}$ext"
        var i = 2
        while (!used.add(path)) path = "$folder/${safe(name)}-${i++}$ext"
        return path
    }

    private fun ZipOutputStream.text(name: String, value: String) {
        putNextEntry(ZipEntry(name)); write(value.toByteArray()); closeEntry()
    }

    private fun ZipOutputStream.file(name: String, source: File) {
        putNextEntry(ZipEntry(name)); source.inputStream().use { it.copyTo(this) }; closeEntry()
    }

    private fun export(uri: Uri) = lifecycleScope.launch {
        busy = true; message = ""
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val chosenLuts = luts.filter { "lut:" + it.id in picked }
                val chosenPanos = panos.filter { "pano:" + it.dir.name in picked }
                val used = HashSet<String>()
                ZipOutputStream(requireNotNull(contentResolver.openOutputStream(uri, "wt")).buffered()).use { zip ->
                    zip.text("manifest.json", JSONObject().put("format", "lucida-backup").put("version", 1).put("platform", "android").toString())
                    if (withSettings) {
                        zip.text("android/settings.json", SettingsJsonCodec.encode(settingsRepo.settings.first()))
                        val glass = JSONObject()
                        getSharedPreferences("glassStudio1", 0).all.forEach { (key, value) -> if (value is String) glass.put(key, value) }
                        zip.text("android/glass.json", glass.toString())
                    }
                    for (lut in chosenLuts) {
                        val source = File(lut.filePath)
                        require(source.isFile) { "LUT「${lut.title}」的文件不存在" }
                        zip.file(unique("luts", lut.title, ".cube", used), source)
                    }
                    for (pano in chosenPanos) {
                        val tmp = File.createTempFile("pano-", ".sphere", cacheDir)
                        try {
                            tmp.outputStream().use { SphereIO.pack(pano.dir, it) }
                            zip.file(unique("panos", pano.name, ".sphere", used), tmp)
                        } finally { tmp.delete() }
                    }
                }
                "已导出 ${chosenLuts.size} 个 LUT、${chosenPanos.size} 份全景"
            }
        }
        message = result.getOrElse { "导出失败：${it.message}" }
        busy = false
    }

    private fun ZipFile.text(name: String): String {
        val entry = requireNotNull(getEntry(name)) { "备份包缺少 $name" }
        require(entry.size in 0L..2_000_000L) { "$name 过大" }
        val bytes = java.io.ByteArrayOutputStream()
        val crc = CRC32()
        val size = getInputStream(entry).use { SphereIO.copyLimited(it, bytes, 2_000_000L, crc) }
        require(size == entry.size && crc.value == entry.crc) { "$name 校验失败" }
        return bytes.toString("UTF-8")
    }

    private fun open(uri: Uri) = lifecycleScope.launch {
        busy = true; message = ""
        val result = withContext(Dispatchers.IO) {
            runCatching {
                requireNotNull(contentResolver.openInputStream(uri)).use { input -> archive.outputStream().use { SphereIO.copyLimited(input, it, 4_294_967_295L) } }
                ZipFile(archive).use { zip ->
                    val manifest = JSONObject(zip.text("manifest.json"))
                    require(manifest.optInt("version") == 1) { "不支持此备份版本，请更新澄影" }
                    require(manifest.optString("format") == "lucida-backup") { "这不是澄影备份包" }
                    val entries = zip.entries().iterator().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
                    require(entries.distinct().size == entries.size) { "备份内有重复路径" }
                    entries
                        .filter { it.startsWith("luts/") || it.startsWith("panos/") || it == "android/settings.json" }.also { require(it.isNotEmpty()) { "没有可导入的项目，跨平台仅支持 LUT 和全景" } }
                }
            }
        }
        result.onSuccess { incoming = it; chosen = it.toSet() }.onFailure { message = "无法读取：${it.message}" }
        busy = false
    }

    private fun restore() = lifecycleScope.launch {
        busy = true; message = ""
        val names = incoming.orEmpty().filter { it in chosen }
        var lutCount = 0
        var panoCount = 0
        var skipped = 0
        val failures = mutableListOf<String>()
        withContext(Dispatchers.IO) {
            val work = File(cacheDir, "backup-work")
            work.deleteRecursively(); work.mkdirs()
            runCatching {
                ZipFile(archive).use { zip ->
                    val library = SphereLibrary(this@BackupActivity)
                    for (name in names) {
                        val leaf = name.substringAfterLast('/')
                        runCatching {
                            if (name == "android/settings.json") {
                                val decoded = requireNotNull(SettingsJsonCodec.decode(zip.text(name))) { "设置内容无效" }
                                val edit = getSharedPreferences("glassStudio1", 0).edit()
                                if (zip.getEntry("android/glass.json") != null) {
                                    val glass = JSONObject(zip.text("android/glass.json"))
                                    for (key in glass.keys()) {
                                        val value = glass.getString(key)
                                        decodeGlass(value)
                                        edit.putString(key, value)
                                    }
                                }
                                settingsRepo.update { decoded }
                                edit.apply()
                            } else {
                                require(leaf.isNotBlank() && leaf != "." && leaf != "..") { "文件名无效" }
                                val tmp = File(work, leaf)
                                val entry = requireNotNull(zip.getEntry(name))
                                val crc = CRC32()
                                val size = zip.getInputStream(entry).use { input ->
                                    tmp.outputStream().use { SphereIO.copyLimited(input, it, SphereIO.MAX, crc) }
                                }
                                require(size == entry.size && crc.value == entry.crc) { "备份文件校验失败" }
                                if (name.startsWith("luts/")) {
                                    val summary = importLut(parseLut.parseFile(tmp))
                                    require(summary.importedCount + summary.duplicateCount > 0) { "不是可用的 LUT" }
                                    lutCount += summary.importedCount
                                    skipped += summary.duplicateCount
                                } else {
                                    val created = ZipFile(tmp).use { JSONObject(it.text(SphereIO.META)).optString("created") }
                                    if (created.isNotEmpty() && library.list().any { it.meta.optString("created") == created }) skipped++
                                    else { library.load(Uri.fromFile(tmp)); panoCount++ }
                                }
                                tmp.delete()
                            }
                            Unit
                        }.onFailure { failures += "$leaf：${it.message}" }
                    }
                }
            }.onFailure { failures += it.message.orEmpty() }
            work.deleteRecursively()
        }
        message = "已导入 $lutCount 个 LUT、$panoCount 份全景" +
            (if (skipped > 0) "，跳过 $skipped 个已有项目" else "") +
            (if ("android/settings.json" in names) "。玻璃方案重新打开应用后生效" else "") +
            (if (failures.isNotEmpty()) "\n失败：\n" + failures.joinToString("\n") else "")
        incoming = null
        archive.delete()
        busy = false
        reload()
    }

    @Composable
    private fun Screen() {
        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) export(uri)
        }
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) open(uri)
        }
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { finish() }) { Text("返回") }
                Text("备份与迁移", color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
            val pending = incoming
            if (pending == null) {
                Pick("应用设置与玻璃方案", withSettings) { withSettings = it }
                Text("LUT · ${luts.size}", color = Color.Gray)
                luts.forEach { lut -> Item("lut:" + lut.id, lut.title) }
                Text("360° 全景（含原片）· ${panos.size}", color = Color.Gray)
                panos.forEach { pano -> Item("pano:" + pano.dir.name, pano.name) }
                Button(
                    enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    onClick = { exporter.launch("澄影备份-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".zip") },
                ) { Text("导出备份包") }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { importer.launch(arrayOf("*/*")) }) {
                    Text("导入备份包")
                }
            } else {
                Text("备份包内容，默认全部导入", color = Color.Gray)
                pending.forEach { name ->
                    val title = if (name == "android/settings.json") "应用设置与玻璃方案" else name.substringAfterLast('/')
                    Pick(title, name in chosen) { on -> chosen = if (on) chosen + name else chosen - name }
                }
                Button(enabled = !busy && chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = { restore() }) { Text("导入所选") }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { incoming = null; archive.delete() }) { Text("取消") }
            }
            if (busy) CircularProgressIndicator()
            if (message.isNotEmpty()) Text(message, color = Color.White)
        }
    }

    @Composable
    private fun Item(key: String, title: String) =
        Pick(title, key in picked) { on -> picked = if (on) picked + key else picked - key }

    @Composable
    private fun Pick(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Text(title, color = Color.White, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp))
        }
    }
}

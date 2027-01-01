package com.littlekenzy.lumencam.ui.camera

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.domain.model.FilterPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 功能面板的「LUT」快捷条：左右滑动选已导入的 LUT，末尾一张卡片导入新文件。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LutQuickSheet(vm: CameraViewModel, state: CameraUiState, onDismiss: () -> Unit) {
    val luts by vm.quickLuts.collectAsState(initial = emptyList())
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onImportLutUri(uri)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2121214), scrimColor = Color.Transparent) {
        Text("影调 LUT", color = Color.White, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp))
        Text("左右滑动选择，滑到最后可导入自己的 LUT 文件", color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 20.dp, top = 2.dp))
        LazyRow(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "original") {
                val original = state.activeCustomLutName == null && state.look.filter == FilterPreset.ORIGINAL
                LutCard("原画面", null, original) { vm.onFilterSelected(FilterPreset.ORIGINAL) }
            }
            items(luts, key = { it.id }) { lut ->
                LutCard(lut.title, lut.thumbnailPath, state.activeCustomLutName == lut.title) { vm.onApplyImportedLut(lut) }
            }
            item(key = "import") {
                LutCard("导入 LUT", null, false, symbol = "＋") { picker.launch(arrayOf("*/*")) }
            }
        }
    }
}

@Composable
private fun LutCard(title: String, thumbnail: String?, selected: Boolean, symbol: String? = null, onClick: () -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, thumbnail) {
        value = thumbnail?.let { path -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() } }
    }
    Column(Modifier.width(96.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width = 96.dp, height = 72.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .border(3.dp, if (selected) ChengyingUi.Accent else Color.Transparent, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val image = bitmap
            if (image != null) {
                Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(symbol ?: title.take(2), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
            color = if (selected) ChengyingUi.Accent else Color.White, modifier = Modifier.padding(top = 6.dp))
    }
}

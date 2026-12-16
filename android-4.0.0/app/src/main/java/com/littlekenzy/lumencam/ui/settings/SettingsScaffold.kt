package com.littlekenzy.lumencam.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.glass.GlassSwitch
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi

/**
 * 澄影风格设置页公共组件（全部重写，严格对照 iOS 澄影 3.10.0 设计）：
 * - [SettingsGroupCard]：深色玻璃圆角卡片（24dp 圆角，PanelBg）
 * - [SettingsGroupHeader]：黄色分组标题（Accent）+ 右侧细金线（Hairline）
 * - [SettingsRow]：主标题白 + 副标题灰 + 右侧控件的标准行
 * - [SettingsToggleRow]：带开关的行（开启 = 黄色轨道 Accent）
 * - [SettingsSegmentRow]：分段控件行（玻璃胶囊，选中亮胶囊）
 * - [SOON_LABEL]：副标题里常见的「即将可用」灰色小标签文案
 */

/** 深色玻璃圆角卡片（24dp 圆角） */
@Composable
fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(24.dp))
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        content()
    }
}

/** 黄色分组标题 + 右侧细金线 */
@Composable
fun SettingsGroupHeader(title: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = ChengyingUi.Accent,
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(ChengyingUi.Accent.copy(alpha = 0.35f)),
        )
    }
}

/** 主标题白 + 副标题灰 + 右侧控件的标准行 */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    leading: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val base = modifier
        .fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(role = Role.Button) { onClick() } else Modifier)
        .padding(vertical = 11.dp)
    Row(base, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = ChengyingUi.Accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/** 带开关的行（开启 = 黄色轨道 Accent，关闭 = 灰轨道） */
@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        trailing = {
            GlassSwitch(
                checked = checked,
                onCheckedChange = onChange,
                activeColor = ChengyingUi.Accent,
            )
        },
        onClick = { onChange(!checked) },
    )
}

/** 分段控件行（玻璃胶囊，选中项亮胶囊，其他项透明底白字） */
@Composable
fun SettingsSegmentRow(
    items: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsRow(
        title = "",
        subtitle = null,
        modifier = modifier.padding(vertical = 0.dp),
        trailing = {
            Row(
                Modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val isSelected = item == selected
                    Box(
                        Modifier
                            .liquidGlass(RoundedCornerShape(20.dp))
                            .background(if (isSelected) ChengyingUi.Accent.copy(alpha = 0.15f) else Color.Transparent)
                            .clickable(role = Role.Button, onClick = { onSelect(item) })
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            item,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) ChengyingUi.Accent else Color.White.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        },
    )
}

/** 单选列表行（右侧黄色对勾） */
@Composable
fun SettingsRadioRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier.fillMaxWidth().clickable(role = Role.Button) { onClick() }.padding(vertical = 11.dp),
        trailing = {
            androidx.compose.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.Rounded.Check,
                contentDescription = null,
                tint = if (selected) ChengyingUi.Accent else Color.Transparent,
                modifier = Modifier.size(20.dp),
            )
        },
    )
}

/** 副标题里常见的「即将可用」灰色小标签文案 */
const val SOON_LABEL = "即将可用"
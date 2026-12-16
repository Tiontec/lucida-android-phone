package com.littlekenzy.lumencam.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * 成影相机的界面主题色（第一版 UI 转换用）。
 * 只用于界面控件；液态玻璃的颜色保持原样，不要改这里的值去影响玻璃效果。
 */
object ChengyingUi {
    /** 强调色：选中文字、选中档位（成影的黄色） */
    val Accent = Color(0xFFFFD60A)
    /** 顶部胶囊、面板的底色 */
    val PillBg = Color(0xB8121214)
    /** 较实的面板底色 */
    val PanelBg = Color(0xEB1E1E20)
    /** 录制、警示色 */
    val RecordRed = Color(0xD9E61A1A)
    /** 次要文字（白色 70%） */
    val TextDim = Color(0xB3FFFFFF)
    /** 分隔线、描边（白色 16%） */
    val Hairline = Color(0x29FFFFFF)
}

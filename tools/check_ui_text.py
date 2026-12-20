"""Check actual DEX string constants including runtime-generated timeline labels."""
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as apk:
    dex = b''.join(apk.read(p) for p in apk.namelist() if p.endswith('.dex'))

en = ["Locked to ", "1× live", "× live", "× bounce", "× slow", "hold %.1f s",
      "Fast-start MP4", "Software encoder will be used", "Tap a subject to select",
      "Using offline fast fill", "Suggested ·", "Hold photo to compare", "Download AI model",
      "Scale −", "Rotate −5°", "None (native cadence)", "No hardware %s encoder detected"]
cn = ["图库", "精选集", "实况照片", "最近 7 天", "日期、文件名、相簿或类型", "已锁定时长", "实况 1 次", "定格 %.1f 秒", "补帧方式", "本机将使用软件编码",
      "时长", "片段", "画质", "调色", "音频", "导出", "长按对比原图", "轻点选中主体",
      "缩小", "放大", "左转 5°", "右转 5°", "建议移除", "灰尘斑点", "下载模型",
      "自动", "人物", "物体", "电线", "扩图", "移动", "照片信息", "拍摄帧率", "感光度"]
wrong = [s for s in en if s.encode() in dex]
missing = [s for s in cn if s.encode() not in dex]
if wrong or missing:
    sys.exit(f"Unexpected English: {wrong}, missing Chinese: {missing}")
print(f"APK strings: {len(cn)} Chinese markers present and {len(en)} legacy phrases absent")

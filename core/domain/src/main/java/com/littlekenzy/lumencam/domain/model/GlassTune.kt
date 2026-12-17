package com.littlekenzy.lumencam.domain.model

enum class Dial(val title:String, val initial:Int, val high:Int=100, val low:Int=0, val unit:String="%") {
    CLEAR("透明度",62), BLUR("模糊",0), BEND("折射",100,200), EDGE("边缘厚度",12,30,0," dp"),
    SPLIT("色散",25), SAT("饱和度",100,200), LIGHT("亮度",100,180), CONTRAST("对比度",100,200),
    TINT("渐变浓度",0), SHINE("高光强度",100,200), WIDTH("高光宽度",100,300),
    ANGLE("高光方向",45,360,0,"°"), FLOW("流光速度",0), SHADOW("阴影深度",100,200),
    AUTO("明暗适应",0,1), GYRO("跟随手机倾斜",0,1),
    PRESS("按压幅度",100,200), SPRING("回弹强度",100,200), SPEED("动画速度",100,200,25),
    PULL("液态拉伸",100,200), MOTION("面板动效",0,2), VIBE("触觉强度",0)
}

data class GlassTune(val values:Map<Dial,Int> = emptyMap(), val start:Int=0x77CAFF, val end:Int=0xAD8BFF) {
    operator fun get(d:Dial) = values[d] ?: d.initial
    fun ratio(d:Dial) = get(d)/100f
    fun set(d:Dial,v:Int) = copy(values=values+(d to v.coerceIn(d.low,d.high)))
}

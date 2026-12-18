package com.littlekenzy.lumencam.ui.panorama

import android.content.Context
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import android.view.GestureDetector
import android.view.ScaleGestureDetector
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

internal class SphereViewer(context:Context,private val image:File,private val failure:(String)->Unit) :
    GLSurfaceView(context),GLSurfaceView.Renderer {
    private var program=0
    private val vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)); position(0) }
    @Volatile private var yaw=0.0
    @Volatile private var pitch=0.0
    @Volatile private var fov=75.0
    private var aspect=1f
    private val zoom=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(detector:ScaleGestureDetector):Boolean {
            fov=(fov/detector.scaleFactor).coerceIn(5.0,170.0)
            requestRender()
            return true
        }
    })
    private val drag=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onDoubleTap(e:MotionEvent):Boolean { reset();return true }
        override fun onScroll(e1:MotionEvent?,e2:MotionEvent,distanceX:Float,distanceY:Float):Boolean {
            if(!zoom.isInProgress && e2.pointerCount==1) {
                val k=2*tan(Math.toRadians(min(fov,120.0))*.5)/max(height,1)
                yaw+=distanceX*k
                pitch=(pitch-distanceY*k).coerceIn(-PI/2,PI/2)
                requestRender()
            }
            return true
        }
    })
    fun reset() { yaw=0.0;pitch=0.0;fov=75.0;requestRender() }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        zoom.onTouchEvent(event)
        drag.onTouchEvent(event)
        return true
    }
    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode=RENDERMODE_WHEN_DIRTY
    }
    private fun shader(type:Int,src:String):Int {
        val id=glCreateShader(type)
        glShaderSource(id,src);glCompileShader(id)
        val status=IntArray(1)
        glGetShaderiv(id,GL_COMPILE_STATUS,status,0)
        check(status[0]==1)
        return id
    }
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?) {
        program=0
        try {
            val v=shader(GL_VERTEX_SHADER,"attribute vec2 p; varying vec2 uv; void main(){uv=p;gl_Position=vec4(p,0.,1.);}")
            val f=shader(GL_FRAGMENT_SHADER,"""
                precision highp float;
                varying vec2 uv;
                uniform sampler2D pano;
                uniform mat3 camera;
                uniform vec2 plane;
                void main(){
                    vec3 d=normalize(camera*vec3(uv*plane,-1.0));
                    float x=0.5+atan(d.x,-d.z)*0.159154943;
                    float y=0.5-asin(clamp(d.y,-1.0,1.0))*0.318309886;
                    gl_FragColor=texture2D(pano,vec2(fract(x),clamp(y,0.0,1.0)));
                }
            """)
            val pipeline=glCreateProgram()
            glAttachShader(pipeline,v);glAttachShader(pipeline,f)
            glBindAttribLocation(pipeline,0,"p");glLinkProgram(pipeline)
            glDeleteShader(v);glDeleteShader(f)
            val status=IntArray(1)
            glGetProgramiv(pipeline,GL_LINK_STATUS,status,0);check(status[0]==1)
            glUseProgram(pipeline)
            val texture=IntArray(1)
            glGenTextures(1,texture,0);glBindTexture(GL_TEXTURE_2D,texture[0])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            glGetIntegerv(GL_MAX_TEXTURE_SIZE,status,0)
            val bmp=decode(image,min(status[0],4096))
            try { GLUtils.texImage2D(GL_TEXTURE_2D,0,bmp,0) } finally { bmp.recycle() }
            check(glGetError()==GL_NO_ERROR)
            program=pipeline
        } catch (_:Throwable) { post { failure("无法载入全景纹理，请检查图片或可用内存") } }
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {
        aspect=w.toFloat()/max(h,1); glViewport(0,0,w,h)
    }
    override fun onDrawFrame(gl:GL10?) {
        if(program==0) return
        val r=pose(yaw,pitch)
        val transposed=FloatArray(9){ r[(it%3)*3+it/3].toFloat() }
        val ty=tan(Math.toRadians(fov)*.5).toFloat()
        glUniformMatrix3fv(glGetUniformLocation(program,"camera"),1,false,transposed,0)
        glUniform2f(glGetUniformLocation(program,"plane"),ty*aspect,ty)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0,2,GL_FLOAT,false,0,vertices)
        glDrawArrays(GL_TRIANGLE_STRIP,0,4)
    }
}

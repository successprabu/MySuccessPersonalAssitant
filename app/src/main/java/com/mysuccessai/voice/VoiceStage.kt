package com.mysuccessai.voice

import android.content.Context
import android.graphics.*
import android.widget.FrameLayout
import kotlin.math.*

class VoiceStage(ctx: Context) : FrameLayout(ctx) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val density = resources.displayMetrics.density
    private var glow: Shader? = null
    private var level = 0f
    init { setWillNotDraw(false) }
    fun volume(db: Float) {
        level = (db / 10f).coerceIn(0f,1f)
        postInvalidateOnAnimation()
    }
    override fun onSizeChanged(w: Int,h: Int,oldW: Int,oldH: Int) {
        glow = RadialGradient(w/2f,h/2f,max(1f,h/2f),
            intArrayOf(0xCCAF8039.toInt(),0x80876839.toInt(),0x002E68FC),
            floatArrayOf(0f,.68f,1f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        val x = width/2f
        val y = height/2f
        val phase = android.os.SystemClock.uptimeMillis()/950f
        val breath = 1.8f*sin(phase)
        if (isShown() && windowVisibility==VISIBLE) postInvalidateDelayed(if (level>0) 48L else 100L)
        pen.style = Paint.Style.FILL
        pen.shader = glow
        c.drawCircle(x,y,y,pen)
        pen.shader = null
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = density
        pen.color = 0x95FFE5AC.toInt()
        c.drawCircle(x,y,(54+breath+level*7)*density,pen)
        pen.color = 0x657E94FF
        c.drawCircle(x,y,(62-breath+level*9)*density,pen)
        pen.strokeWidth = 3*density
        pen.shader = SweepGradient(x,y,intArrayOf(0xFFFFDA89.toInt(),0xFFBD893E.toInt(),0xFFFFDA89.toInt()),null)
        val r=(56+breath)*density
        c.drawArc(x-r,y-r,x+r,y+r,phase*36f,102f,false,pen)
        c.drawArc(x-r,y-r,x+r,y+r,phase*36f+180f,102f,false,pen)
        pen.shader=null
        for (side in listOf(-1,1)) for (i in 0..12) {
            val pos = x+side*(76+i*6)*density
            val half = (2+abs(sin(i*1.18f+level*4+phase))*(13-i)*(1+level*2))*density
            pen.color = if (side < 0) 0xFFFFD688.toInt() else 0xFFF2C67D.toInt()
            pen.alpha = 240-i*15
            c.drawLine(pos,y-half,pos,y+half,pen)
        }
    }
}

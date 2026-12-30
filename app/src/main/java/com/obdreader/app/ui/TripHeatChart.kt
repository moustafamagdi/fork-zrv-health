package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.obdreader.app.obd.Temperature
import com.obdreader.app.obd.TripHeat
import java.util.Locale
import kotlin.math.*

internal class TripHeatChart(context: Context, private val heat: TripHeat) : View(context) {
    private val trip = heat.trip
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11*dp }
    private val leftEdge = 44*dp
    private val rightEdge get() = width-14*dp
    private val topEdge = 18*dp
    private val bottomEdge get() = height-29*dp
    private val min = (heat.data.mapNotNull { (s,v) -> v?.let { s.read(trip.frames[it.low]) } }.minOrNull() ?: 0.0).let { floor(it/10)*10 }
    private val max = ceil((heat.data.mapNotNull { (s,v) -> v?.let { s.read(trip.frames[it.high]) } }.maxOrNull() ?: 0.0)/10)*10
    private val step = ceil((max-min)/20).coerceAtLeast(1.0)*5
    private val paths = mutableMapOf<Temperature,Path>()
    private val dots = mutableMapOf<Temperature,List<Int>>()
    var select: (Double) -> Unit = {}
    var update: (Double) -> Unit = {}
    var seconds = 0.0
        set(value) { field = value; update(value); invalidate() }

    init { setBackgroundColor(0xff13212c.toInt()) }

    fun shade(sensor: Temperature) = when (sensor) {
        Temperature.COOLANT -> 0xff57cbff.toInt()
        Temperature.CVT -> 0xffffb644.toInt()
        Temperature.OIL -> 0xffda99ff.toInt()
    }

    private fun x(time: Double) = leftEdge + (rightEdge-leftEdge)*(time/trip.duration.coerceAtLeast(0.001)).toFloat()
    private fun y(value: Double) = bottomEdge - (bottomEdge-topEdge)*((value-min)/(4*step)).toFloat()

    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        for ((sensor, stats) in heat.data) {
            if (stats == null) continue
            val path = Path()
            val isolated = mutableListOf<Int>()
            for (run in stats.runs) {
                if (run.first == run.last) isolated.add(run.first)
                for (index in run) {
                    val frame = trip.frames[index]
                    val px = x(frame.time-trip.start)
                    val py = y(sensor.read(frame)!!)
                    if (index == run.first) path.moveTo(px,py) else path.lineTo(px,py)
                }
            }
            paths[sensor] = path
            dots[sensor] = isolated
        }
    }

    override fun onDraw(c: Canvas) {
        paint.style = Paint.Style.FILL
        paint.strokeWidth = dp
        paint.color=0x77ff811f
        for(g in trip.report.gaps) c.drawRect(x(g.from),topEdge,maxOf(x(g.from)+2*dp,x(g.to)),bottomEdge,paint)
        for (i in 0..4) {
            val value = min+i*step
            paint.color = 0xff354957.toInt()
            c.drawLine(leftEdge,y(value),rightEdge,y(value),paint)
            paint.color = 0xffc7d6df.toInt()
            paint.textAlign = Paint.Align.RIGHT
            c.drawText(value.toInt().toString()+"°",leftEdge-6*dp,y(value)+4*dp,paint)
        }
        val ticks = if (width/dp < 350 || trip.duration >= 3600) 2 else 4
        for (i in 0..ticks) {
            val time = trip.duration*i/ticks
            val s = time.toInt()
            val clock = if (trip.duration < 3600) String.format(Locale.US,"%02d:%02d",s/60,s%60)
                else String.format(Locale.US,"%d:%02d:%02d",s/3600,s/60%60,s%60)
            paint.textAlign = when(i) { 0 -> Paint.Align.LEFT; ticks -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            c.drawText(clock,x(time),height-8*dp,paint)
        }
        val index = trip.indexAt(seconds)
        val frame = trip.frames[index]
        paint.color = 0x99ffffff.toInt()
        c.drawLine(x(seconds),topEdge,x(seconds),bottomEdge,paint)
        for ((sensor,path) in paths) {
            paint.color = shade(sensor)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2*dp
            c.drawPath(path,paint)
            paint.style = Paint.Style.FILL
            for (i in dots.getValue(sensor)) {
                val f = trip.frames[i]
                c.drawCircle(x(f.time-trip.start),y(sensor.read(f)!!),2*dp,paint)
            }
            val value = sensor.read(frame)
            if (value != null && seconds+trip.start-frame.time <= 2)
                c.drawCircle(x(seconds),y(value),4*dp,paint)
        }
    }

    private var touchX = Float.NaN
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touchX = event.x
            MotionEvent.ACTION_UP -> { touchX = event.x; performClick() }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (touchX.isNaN()) select((seconds+10).coerceAtMost(trip.duration))
        else select(((touchX-leftEdge)/(rightEdge-leftEdge).coerceAtLeast(1f)).coerceIn(0f,1f)*trip.duration)
        touchX = Float.NaN
        return true
    }
}

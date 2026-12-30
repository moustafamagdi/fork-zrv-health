package com.obdreader.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.obdreader.app.obd.TripHeat
import com.obdreader.app.obd.TripReplay
import java.util.Locale

/** Independent scales with one clock and cursor. No unit conversions between lanes. */
internal class DriveChart(context: Context, private val heat: TripHeat) : View(context) {
    private val trip = heat.trip
    private val d = resources.displayMetrics.density
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12*d }
    private inner class Lane(val unit: String,val color: Int,val read: (TripReplay.Frame)->Double?) {
        val path = Path()
        val stats = heat.stats(read)
        val max = stats?.let { read(trip.frames[it.high]) }?.coerceAtLeast(1.0) ?: 1.0
    }
    private val lanes = listOf(
        Lane("km/h",0xff61caff.toInt()) { it.speed },
        Lane("RPM",0xffffb644.toInt()) { it.rpm },
        Lane("L/h",0xff43dfbb.toInt()) { it.flow },
        Lane("Load %",0xffe19fff.toInt()) { it.load },
        Lane("Idle 0/1",0xfff7cd74.toInt()) { f ->
            if (f.speed==null || f.rpm==null) null else if (f.speed==0.0 && f.rpm>400) 1.0 else 0.0
        }
    )
    var select: (Double) -> Unit = {}
    var seconds = 0.0
        set(value) { field = value; invalidate() }
    private val laneHeight get() = (height-27*d)/lanes.size
    private val span get() = (width-32*d).coerceAtLeast(1f)
    private fun x(t: Double) = 16*d + span*(t/trip.duration.coerceAtLeast(0.001)).toFloat()
    private fun y(i: Int,ratio: Double) = (i+1)*laneHeight - 5*d - (laneHeight-34*d)*ratio.toFloat()
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        for ((i,lane) in lanes.withIndex()) {
            lane.path.reset()
            for (run in lane.stats?.runs.orEmpty()) for (index in run) {
                val f = trip.frames[index]
                val px = x(f.time-trip.start)
                val py = y(i,lane.read(f)!!/lane.max)
                if (index == run.first) lane.path.moveTo(px,py) else lane.path.lineTo(px,py)
                if (run.first == run.last) lane.path.lineTo(px+d,py)
            }
        }
    }
    private fun clock(time: Double) = String.format(Locale.US,"%02d:%02d",time.toInt()/60,time.toInt()%60)
    override fun onDraw(c: Canvas) {
        c.drawColor(0xff13212c.toInt())
        pen.style=Paint.Style.FILL
        pen.color=0x77ff811f
        for(g in trip.report.gaps) c.drawRect(x(g.from),0f,maxOf(x(g.from)+2*d,x(g.to)),height.toFloat(),pen)
        val frame = trip.frames[trip.indexAt(seconds)]
        for ((i,lane) in lanes.withIndex()) {
            pen.strokeWidth = d
            pen.color = 0xff364955.toInt()
            c.drawLine(16*d,y(i,0.0),width-16*d,y(i,0.0),pen)
            pen.color = lane.color
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 1.6f*d
            c.drawPath(lane.path,pen)
            pen.style = Paint.Style.FILL
            val value = lane.read(frame)?.takeIf { seconds+trip.start-frame.time <= 2 }
            val label = value?.let { String.format(Locale.US,if (i==2) "%.2f" else "%.0f",it) } ?: "—"
            pen.textAlign = Paint.Align.LEFT
            c.drawText(label+" "+lane.unit,16*d,i*laneHeight+19*d,pen)
            if (value != null) c.drawCircle(x(seconds),y(i,value/lane.max),3*d,pen)
        }
        pen.color = 0xbbe6efff.toInt()
        pen.strokeWidth = d
        c.drawLine(x(seconds),24*d,x(seconds),3*laneHeight,pen)
        c.drawText("00:00",16*d,height-9*d,pen)
        pen.textAlign = Paint.Align.CENTER
        c.drawText(clock(seconds),width/2f,height-9*d,pen)
        pen.textAlign = Paint.Align.RIGHT
        c.drawText(clock(trip.duration),width-16*d,height-9*d,pen)
    }
    private var tap = Float.NaN
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) { tap = event.x; performClick() }
        return true
    }
    override fun performClick(): Boolean {
        super.performClick()
        select(if (tap.isNaN()) (seconds+10).coerceAtMost(trip.duration)
            else ((tap-16*d)/span).coerceIn(0f,1f)*trip.duration)
        tap = Float.NaN
        return true
    }
}

package com.obdreader.app.ui

import android.content.Context
import android.graphics.*
import android.util.LruCache
import android.view.*
import com.obdreader.app.obd.TripReplay
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/** Offline vector track. Network requests start only after opting in on this screen. */
class TripMap(context: Context, private val trip: TripReplay) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tileBounds = RectF()
    private val x = DoubleArray(trip.frames.size)
    private val y = DoubleArray(trip.frames.size)
    private var left = 1.0
    private var right = 0.0
    private var topY = 1.0
    private var bottomY = 0.0
    private var cx = 0.5
    private var cy = 0.5
    private var zoom = 1.0
    private val tileZoom get() = ceil(zoom).toInt().coerceAtMost(18)
    private val span get() = 256.0 * d * 2.0.pow(zoom)
    private val tiles = LruCache<String, Bitmap>(48)
    @Volatile private var trimmed = false
    private val pending = mutableSetOf<String>()
    private val failed = mutableSetOf<String>()
    private val permits = Semaphore(2)
    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    var onFailure: () -> Unit = {}
    var select: (Int) -> Unit = {}
    var onOnline: (Boolean) -> Unit = {}
    var online = false
        set(value) {
            field = value
            onOnline(value)
            if (!value) scope.coroutineContext.cancelChildren()
            failed.clear()
            invalidate()
        }
    var cursor = 0
        set(value) { field = value; invalidate() }
    private val track = Picture()
    init { if (android.os.Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE,null) }
    private var dirty = true
    private fun redraw() { dirty = true; invalidate() }

    init {
        isClickable = true
        for (part in trip.segments) for (i in part) {
            val (lat, lon) = trip.frames[i].fix!!
            x[i] = (lon + 180) / 360
            y[i] = (1 - asinh(tan(Math.toRadians(lat.coerceIn(-85.0511, 85.0511)))) / PI) / 2
            left = min(left, x[i]); right = max(right, x[i])
            topY = min(topY, y[i]); bottomY = max(bottomY, y[i])
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()
    fun fit() {
        cx = (left + right) / 2
        cy = (topY + bottomY) / 2
        val world = min((width - 88*d).coerceAtLeast(1f) / max(1e-6, right-left),
            (height - 88*d).coerceAtLeast(1f) / max(1e-6, bottomY-topY))
        zoom = log2(world / (256*d)).coerceIn(1.0, 18.0)
        redraw()
    }
    fun scaleBy(amount: Double, px: Float = width/2f, py: Float = height/2f) {
        val old = span
        zoom = (zoom + amount).coerceIn(1.0, 18.0)
        cx = (cx + (px-width/2f)*(1/old-1/span)).coerceIn(0.0,1.0)
        cy = (cy + (py-height/2f)*(1/old-1/span)).coerceIn(0.0,1.0)
        redraw()
    }
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scaleBy(log2(detector.scaleFactor.toDouble()), detector.focusX, detector.focusY)
            return true
        }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!pinch.isInProgress) {
                cx = (cx + dx / span).coerceIn(0.0,1.0)
                cy = (cy + dy / span).coerceIn(0.0,1.0)
                redraw()
            }
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { scaleBy(1.0, e.x, e.y); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            performClick()
            var distance = 32*d
            var best = -1
            for (part in trip.segments) for (i in part) {
                val delta = hypot(px(i)-e.x, py(i)-e.y)
                if (delta < distance) { distance = delta; best = i }
            }
            if (best >= 0) select(best)
            return true
        }
    })
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(event.actionMasked !in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL))
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
    override fun onDetachedFromWindow() { scope.cancel(); super.onDetachedFromWindow() }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!scope.isActive) scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    }

    private fun px(i: Int) = ((x[i]-cx)*span + width/2f).toFloat()
    private fun py(i: Int) = ((y[i]-cy)*span + height/2f).toFloat()
    private fun load(key: String, z: Int, a: Int, b: Int) {
        if (key in failed || !pending.add(key)) return
        scope.launch {
            try {
                delay(180)
                permits.withPermit {
                    val size = span / (1 shl z)
                    if (!online || z != tileZoom || abs((a+.5)*size-cx*span) > (width+size)/2 ||
                        abs((b+.5)*size-cy*span) > (height+size)/2) return@withPermit
                    val bitmap = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "street-tiles").apply { mkdirs() }
                        if (!trimmed) {
                            trimmed = true
                            dir.listFiles()?.filter { System.currentTimeMillis()-it.lastModified() >= 7L*86400000 }
                                ?.forEach { it.delete() }
                        }
                        val file = File(dir, key)
                        if (file.exists() && System.currentTimeMillis()-file.lastModified() < 7L*86400000)
                            BitmapFactory.decodeFile(file.path)?.let { return@withContext it }
                        val connection = URL("https://tile.openstreetmap.org/$z/$a/$b.png").openConnection() as HttpURLConnection
                        connection.setRequestProperty("User-Agent", "ZRVHealth/2.16.14 (https://github.com/moustafamagdi/fork-zrv-health)")
                        connection.connectTimeout = 7000
                        connection.readTimeout = 9000
                        val bytes = try { connection.inputStream.use { it.readBytes() } } finally { connection.disconnect() }
                        val decoded = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                        file.writeBytes(bytes)
                        decoded
                    }
                    tiles.put(key, bitmap)
                    invalidate()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed.add(key); if (online) onFailure() }
            finally { pending.remove(key) }
        }
    }
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xff17242d.toInt())
        paint.color = 0xff23343e.toInt()
        paint.strokeWidth = d
        val grid = (32*d).toInt().coerceAtLeast(1)
        for (i in 0..width step grid) canvas.drawLine(i.toFloat(),0f,i.toFloat(),height.toFloat(),paint)
        for (i in 0..height step grid) canvas.drawLine(0f,i.toFloat(),width.toFloat(),i.toFloat(),paint)
        if (online) {
            val z = tileZoom
            val n = 1 shl z
            val side = span / n
            val ox = cx*span - width/2f
            val oy = cy*span - height/2f
            for (a in max(0,floor(ox/side).toInt())..min(n-1,((ox+width)/side).toInt()))
                for (b in max(0,floor(oy/side).toInt())..min(n-1,((oy+height)/side).toInt())) {
                    val key = "$z-$a-$b.png"
                    val tile = tiles.get(key)
                    if (tile == null) load(key,z,a,b) else {
                        val l = (a*side-ox).toFloat(); val t = (b*side-oy).toFloat()
                        tileBounds.set(l,t,l+side.toFloat()+1,t+side.toFloat()+1)
                        canvas.drawBitmap(tile,null,tileBounds,paint)
                    }
                }
        }
        if (dirty) {
            drawPath(track.beginRecording(width, height))
            track.endRecording()
            dirty = false
        }
        canvas.drawPicture(track)
        if (cursor >= 0 && trip.frames[cursor].fix != null) {
            dot(canvas,cursor,9f,Color.WHITE)
            dot(canvas,cursor,6f,0xff176ee8.toInt())
        }
    }
    private fun dot(c: Canvas, i: Int, size: Float, color: Int) {
        paint.color = color
        c.drawCircle(px(i),py(i),size*d,paint)
    }
    var layer = 0
        set(value) { field = value; invalidate() }
    private fun drawPath(c: Canvas) {
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xff9099a5.toInt()
        paint.strokeWidth = 2*d
        paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(5*d, 6*d), 0f)
        trip.segments.zipWithNext { a,b ->
            c.drawLine(px(a.last()),py(a.last()),px(b.first()),py(b.first()),paint)
        }
        paint.pathEffect = null
        for (outline in listOf(true,false)) {
            paint.strokeWidth = (if (outline) 7f else 4f)*d
            for (part in trip.segments) {
                var last = part.first()
                for (i in part) {
                    if (i != part.last() && abs(px(i)-px(last))+abs(py(i)-py(last)) < 1.5f) continue
                    val f = trip.frames[i]
                    val v = when(layer) {
                        1 -> f.flow?.times(20)
                        2 -> f.coolant?.minus(40)?.times(4.0/3.0)
                        3 -> f.cvt?.minus(20)?.times(2)
                        else -> f.speed
                    }
                    paint.color = if (outline) 0xff10202c.toInt() else when {
                        v == null -> Color.LTGRAY
                        v < 40 -> 0xff21d6bd.toInt()
                        v < 80 -> 0xffffbc42.toInt()
                        else -> 0xffff5858.toInt()
                    }
                    c.drawLine(px(last),py(last),px(i),py(i),paint)
                    last = i
                }
            }
        }
        for (e in trip.events) if (trip.frames[e.index].fix != null) {
            dot(c,e.index,8f,0xff152332.toInt())
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 12*d
            paint.color = Color.WHITE
            c.drawText(when (e.kind) { TripReplay.Kind.STOP -> "■"; TripReplay.Kind.ACCEL -> "+"; else -> "−" },
                px(e.index),py(e.index)+4*d,paint)
        }
        for (gap in trip.report.gaps) {
            val i=gap.anchor
            if (trip.frames[i].fix==null) continue
            dot(c,i,10f,0xffff811f.toInt())
            paint.textAlign=Paint.Align.CENTER
            paint.textSize=16*d
            paint.color=Color.BLACK
            c.drawText("!",px(i),py(i)+5*d,paint)
        }
        for ((i, symbol) in listOf(trip.segments.first().first() to "A",trip.segments.last().last() to "B")) {
            val offset = if (symbol == "A") -16*d else 16*d
            paint.color = if (symbol == "A") 0xff007d68.toInt() else 0xffbf3829.toInt()
            paint.strokeWidth = 2*d
            c.drawLine(px(i),py(i),px(i)+offset,py(i)-16*d,paint)
            c.drawCircle(px(i)+offset,py(i)-16*d,11*d,paint)
            paint.color = Color.WHITE
            paint.textSize = 13*d
            paint.textAlign = Paint.Align.CENTER
            c.drawText(symbol,px(i)+offset,py(i)-12*d,paint)
        }
    }
}

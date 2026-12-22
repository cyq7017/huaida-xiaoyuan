package cn.hygxy.campus

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.abs

/**
 * 仿 iOS 26 液态玻璃 (Liquid Glass) 可横向滑动悬浮底部导航栏。
 * - 支持手指按下横向平滑拖动高亮水滴胶囊，松手弹性吸附切换页面；
 * - 中心槽位（索引 2：校园）高亮展示立体蓝色校徽图片（ic_nav_center_emblem）。
 */
class LiquidGlassNavBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class TabSpec(val id: Int, val title: String)

    private val tabs = listOf(
        TabSpec(R.id.nav_today, "今日"),
        TabSpec(R.id.nav_schedule, "课表"),
        TabSpec(R.id.nav_campus, "校园"),
        TabSpec(R.id.nav_portal, "官网"),
        TabSpec(R.id.nav_settings, "设置")
    )

    private var selectedIndex = 0
    private var pillCenterFraction = 0.1f // 0..1 relative across width
    private var glassZoom = 0f // 0f = 常态缩小紧凑态；1f = 点击/拖动放大溢出液态玻璃态
    private var isDragging = false
    private var isPressedDown = false
    private var downX = 0f
    private var lastHoverIdx = 0
    private var accentColor = Color.parseColor("#2563EB")
    private var listener: ((Int) -> Unit)? = null
    private var slideAnimator: ValueAnimator? = null
    private var zoomAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private val centerBitmap: Bitmap? by lazy {
        try {
            BitmapFactory.decodeResource(resources, R.drawable.ic_nav_center_emblem)
        } catch (_: Exception) {
            null
        }
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
    }

    var selectedItemId: Int
        get() = tabs[selectedIndex].id
        set(value) {
            val idx = tabs.indexOfFirst { it.id == value }
            if (idx >= 0) {
                setSelectedIndex(idx, animate = width > 0, notify = true)
            }
        }

    fun setOnItemSelectedListener(cb: (Int) -> Unit) {
        listener = cb
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    private fun isNightMode(): Boolean {
        val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun targetFractionForIndex(idx: Int): Float = (idx + 0.5f) / tabs.size.toFloat()

    private fun animateZoom(target: Float, dur: Long = 220L) {
        zoomAnimator?.cancel()
        val start = glassZoom
        zoomAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = dur
            interpolator = if (target < start) OvershootInterpolator(1.1f) else android.view.animation.DecelerateInterpolator()
            addUpdateListener {
                glassZoom = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun setSelectedIndex(idx: Int, animate: Boolean, notify: Boolean) {
        val safeIdx = idx.coerceIn(0, tabs.lastIndex)
        val changed = safeIdx != selectedIndex
        selectedIndex = safeIdx
        lastHoverIdx = safeIdx
        val targetFrac = targetFractionForIndex(safeIdx)
        slideAnimator?.cancel()
        if (animate) {
            val startFrac = pillCenterFraction
            slideAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
                interpolator = OvershootInterpolator(1.25f)
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    pillCenterFraction = startFrac + (targetFrac - startFrac) * t
                    // 点击切页时瞬间玻璃泡放大再回缩到常态缩小位置
                    if (!isPressedDown && !isDragging) {
                        glassZoom = kotlin.math.sin(t * Math.PI).toFloat().coerceIn(0f, 1f)
                    }
                    invalidate()
                }
                start()
            }
        } else {
            pillCenterFraction = targetFrac
            glassZoom = 0f
            invalidate()
        }
        if (notify) {
            listener?.invoke(tabs[safeIdx].id)
        } else if (changed) {
            invalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0) return super.onTouchEvent(event)
        val w = width.toFloat()
        val tabW = w / tabs.size
        val minCenter = 0.5f / tabs.size
        val maxCenter = 1f - minCenter

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                slideAnimator?.cancel()
                downX = event.x
                isDragging = false
                isPressedDown = true
                lastHoverIdx = (event.x / tabW).toInt().coerceIn(0, tabs.lastIndex)
                animateZoom(1f, 160L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > 6 * density) {
                    isDragging = true
                }
                if (isDragging) {
                    pillCenterFraction = (event.x / w).coerceIn(minCenter, maxCenter)
                    glassZoom = 1f
                    val hoverIdx = (event.x / tabW).toInt().coerceIn(0, tabs.lastIndex)
                    if (hoverIdx != lastHoverIdx) {
                        lastHoverIdx = hoverIdx
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val targetIdx = if (isDragging) {
                    (pillCenterFraction * tabs.size).toInt().coerceIn(0, tabs.lastIndex)
                } else {
                    (event.x / tabW).toInt().coerceIn(0, tabs.lastIndex)
                }
                val wasDragging = isDragging
                isDragging = false
                isPressedDown = false
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                setSelectedIndex(targetIdx, animate = true, notify = true)
                if (wasDragging) animateZoom(0f, 240L)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val dark = isNightMode()
        val padX = 4f * density
        // 上下预留 6dp 透明溢出带，让主体胶囊视觉高度更扁(~52dp)，按下时玻璃水滴可直接超出外框边界
        val padY = 6f * density
        val barRect = RectF(padX, padY, w - padX, h - padY)
        val barH = (barRect.height()).coerceAtLeast(36f * density)
        val radius = barH / 2f

        // 1. 扁平液态玻璃通透外框底色 + 柔和环境投影
        bgPaint.shader = LinearGradient(
            0f, barRect.top, 0f, barRect.bottom,
            if (dark) Color.argb(214, 28, 38, 56) else Color.argb(232, 255, 255, 255),
            if (dark) Color.argb(194, 17, 24, 39) else Color.argb(210, 241, 245, 252),
            Shader.TileMode.CLAMP
        )
        bgPaint.setShadowLayer(10f * density, 0f, 3f * density, Color.argb(if (dark) 95 else 34, 15, 23, 42))
        canvas.drawRoundRect(barRect, radius, radius, bgPaint)
        bgPaint.clearShadowLayer()

        // 顶部镜面玻璃反射高光边缘
        borderPaint.strokeWidth = 1.15f * density
        borderPaint.shader = LinearGradient(
            0f, barRect.top, 0f, barRect.bottom,
            if (dark) Color.argb(115, 255, 255, 255) else Color.argb(240, 255, 255, 255),
            if (dark) Color.argb(30, 148, 163, 184) else Color.argb(85, 203, 213, 225),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(barRect, radius, radius, borderPaint)

        // 2. 滑动液态玻璃水滴：常态缩小贴合内部 (0.78x slotW, 0.78x barH)，按下/滑动放大超出外框 (1.16x slotW, 1.22x barH)
        val innerW = barRect.width()
        val slotW = innerW / tabs.size
        val zoom = glassZoom.coerceIn(0f, 1.15f)
        val scaleW = 0.78f + 0.38f * zoom
        val scaleH = 0.78f + 0.44f * zoom
        val pillW = slotW * scaleW
        val pillH = barH * scaleH
        val pillCenterX = padX + innerW * pillCenterFraction
        val minLeft = (padX + 2f * density - (pillW - slotW * 0.78f) * 0.3f).coerceAtLeast(1f * density)
        val maxRight = (w - padX - 2f * density + (pillW - slotW * 0.78f) * 0.3f).coerceAtMost(w - 1f * density)
        val pillLeft = (pillCenterX - pillW / 2f).coerceIn(minLeft, (maxRight - pillW).coerceAtLeast(minLeft))
        val pillTop = (h - pillH) / 2f
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        val pillR = pillH / 2f

        val tintR = Color.red(accentColor)
        val tintG = Color.green(accentColor)
        val tintB = Color.blue(accentColor)
        // 放大态更通透折射（高光亮白 + 极淡主题色），缩小态柔润高亮底
        val topAlpha = if (dark) (80 - 28 * zoom).toInt() else (40 - 18 * zoom).toInt()
        val botAlpha = if (dark) (44 + 45 * zoom).toInt() else (175 + 45 * zoom).toInt()
        pillPaint.shader = LinearGradient(
            0f, pillRect.top, 0f, pillRect.bottom,
            Color.argb(topAlpha.coerceIn(10, 255), tintR, tintG, tintB),
            Color.argb(botAlpha.coerceIn(30, 240), 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        pillPaint.setShadowLayer((4f + 7f * zoom) * density, 0f, (1.5f + 2f * zoom) * density, Color.argb((30 + 38 * zoom).toInt(), 15, 23, 42))
        canvas.drawRoundRect(pillRect, pillR, pillR, pillPaint)
        pillPaint.clearShadowLayer()

        // 液态玻璃折射外缘描边（放大时出现微妙亮白高光 + 极浅棱镜边）
        pillStrokePaint.strokeWidth = (1.0f + 0.65f * zoom) * density
        pillStrokePaint.shader = LinearGradient(
            pillRect.left, pillRect.top, pillRect.right, pillRect.bottom,
            Color.argb(if (dark) 180 else 250, 255, 255, 255),
            Color.argb((70 + 70 * zoom).toInt(), tintR, tintG, tintB),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(pillRect, pillR, pillR, pillStrokePaint)

        // 3. 绘制 5 个 Tab 图标与标题（中心 idx==2 为校徽）
        val activeIdx = if (isDragging) lastHoverIdx else selectedIndex
        val normalTextColor = if (dark) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
        val barTopY = barRect.top

        for (i in tabs.indices) {
            val cx = padX + slotW * (i + 0.5f)
            val isActive = i == activeIdx
            val itemColor = if (isActive) accentColor else normalTextColor
            val itemZoomScale = if (isActive && zoom > 0.05f) 1f + 0.12f * zoom else 1f

            if (i == 2) {
                // 正中心放置精美校徽图标
                val emblemSize = (if (isActive) 24f else 22f) * density * itemZoomScale
                val cy = barTopY + barH * 0.38f
                val bmp = centerBitmap
                if (bmp != null) {
                    val dst = RectF(cx - emblemSize / 2f, cy - emblemSize / 2f, cx + emblemSize / 2f, cy + emblemSize / 2f)
                    canvas.drawBitmap(bmp, null, dst, bmpPaint)
                }
            } else {
                drawMinimalVectorIcon(canvas, i, cx, barTopY + barH * 0.36f, itemColor, isActive, itemZoomScale)
            }

            textPaint.color = itemColor
            textPaint.textSize = (if (isActive) 9.8f else 9.3f) * density * (if (isActive) (1f + 0.08f * zoom) else 1f)
            textPaint.alpha = if (isActive) 255 else 210
            canvas.drawText(tabs[i].title, cx, barTopY + barH * 0.81f, textPaint)
        }
    }

    private fun drawMinimalVectorIcon(canvas: Canvas, idx: Int, cx: Float, cy: Float, color: Int, active: Boolean, scale: Float = 1f) {
        iconPaint.color = color
        iconPaint.strokeWidth = (if (active) 1.9f else 1.65f) * density
        val r = 7.6f * density * scale
        when (idx) {
            0 -> {
                // 今日：圆角日历 + 圆点
                val box = RectF(cx - r, cy - r * 0.85f, cx + r, cy + r * 0.95f)
                canvas.drawRoundRect(box, 3f * density, 3f * density, iconPaint)
                canvas.drawLine(cx - r, cy - r * 0.25f, cx + r, cy - r * 0.25f, iconPaint)
                canvas.drawLine(cx - r * 0.45f, cy - r * 1.1f, cx - r * 0.45f, cy - r * 0.65f, iconPaint)
                canvas.drawLine(cx + r * 0.45f, cy - r * 1.1f, cx + r * 0.45f, cy - r * 0.65f, iconPaint)
            }
            1 -> {
                // 课表：2x2 课程格子
                val gap = 1.8f * density
                val cell = r * 0.82f
                canvas.drawRoundRect(RectF(cx - cell - gap, cy - cell - gap, cx - gap, cy - gap), 2.2f * density, 2.2f * density, iconPaint)
                canvas.drawRoundRect(RectF(cx + gap, cy - cell - gap, cx + cell + gap, cy - gap), 2.2f * density, 2.2f * density, iconPaint)
                canvas.drawRoundRect(RectF(cx - cell - gap, cy + gap, cx - gap, cy + cell + gap), 2.2f * density, 2.2f * density, iconPaint)
                canvas.drawRoundRect(RectF(cx + gap, cy + gap, cx + cell + gap, cy + cell + gap), 2.2f * density, 2.2f * density, iconPaint)
            }
            3 -> {
                // 官网：地球经纬圈
                canvas.drawCircle(cx, cy, r, iconPaint)
                canvas.drawLine(cx - r, cy, cx + r, cy, iconPaint)
                canvas.drawOval(RectF(cx - r * 0.48f, cy - r, cx + r * 0.48f, cy + r), iconPaint)
            }
            4 -> {
                // 设置：六边形外圈 + 中心圆点
                canvas.drawCircle(cx, cy, r * 0.92f, iconPaint)
                canvas.drawCircle(cx, cy, r * 0.34f, iconPaint)
            }
        }
    }
}

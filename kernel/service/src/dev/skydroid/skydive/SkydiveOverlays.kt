package dev.skydroid.skydive

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.*
import android.view.WindowManager.LayoutParams.*
import android.view.animation.AnimationUtils.currentAnimationTimeMillis
import android.widget.*
import android.content.res.ColorStateList
import dev.skydroid.R
import org.json.JSONObject
import kotlin.math.roundToInt

/** Only the compact control row accepts touches. Artwork uses full-screen coordinates. */
internal class SkydiveOverlays(private val ax: SkydiveWindows, announcementMs: Long,
    stop: () -> Unit) : AutoCloseable {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private fun dp(v: Int) = (v * ax.resources.displayMetrics.density).roundToInt()
    private fun layout(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(w, h, TYPE_ACCESSIBILITY_OVERLAY,
        FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or flags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private val indicatorColor = ax.getColor(R.color.session_indicator_blue)
    private val indicatorWidth = 20
    private val dividerGap = 15
    private val stopLeft = indicatorWidth + 2 * dividerGap
    private val meterWidth = stopLeft + 10
    private val meter = object : View(ax) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val d = resources.displayMetrics.density
        private var voiceBars: VoiceBars? = null
        private var heights: FloatArray? = null

        fun start(voice: Boolean) {
            voiceBars = if (voice) VoiceBars() else null
            heights = voiceBars?.heights ?: floatArrayOf(.25f, .55f, .95f, .55f, .25f)
            invalidate()
        }

        fun level(bands: DoubleArray) {
            if (voiceBars?.level(bands, currentAnimationTimeMillis()) == true) invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (voiceBars?.advance(currentAnimationTimeMillis()) == true) postInvalidateOnAnimation()
            canvas.translate(0f, height / 2f)
            canvas.scale(d, d)
            heights?.let { bars ->
                pen.color = indicatorColor
                pen.strokeWidth = 2.5f
                for (i in bars.indices) {
                    val x = 1.6f + 4.2f * i
                    val h = .6f + 7.8f * bars[i]
                    canvas.drawLine(x, -h, x, h, pen)
                }
            }
            val divider = (indicatorWidth + dividerGap).toFloat()
            pen.color = 0x55ffffff
            canvas.drawRoundRect(divider - .5f, -7f, divider + .5f, 7f, .5f, .5f, pen)
            pen.color = 0xffff5a60.toInt()
            canvas.drawRoundRect(stopLeft.toFloat(), -5f, meterWidth.toFloat(), 5f, 2.3f, 2.3f, pen)
        }
    }
    private val connecting = ProgressBar(ax, null, android.R.attr.progressBarStyleSmall).apply {
        indeterminateTintList = ColorStateList.valueOf(indicatorColor)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val button = FrameLayout(ax).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = InsetDrawable(GradientDrawable().apply {
            setColor(0xff15151a.toInt())
            cornerRadius = dp(32).toFloat()
            setStroke(dp(1), 0x55ffffff)
        }, 0, dp(6), 0, dp(6))
        setPadding(dp(17), dp(6), dp(17), dp(6))
        addView(meter, FrameLayout.LayoutParams(dp(meterWidth), dp(22), Gravity.CENTER))
        addView(connecting, FrameLayout.LayoutParams(dp(indicatorWidth), dp(indicatorWidth),
            Gravity.CENTER_VERTICAL or Gravity.START))
        contentDescription = ax.getString(R.string.stop)
        stateDescription = ax.getString(R.string.connecting)
        filterTouchesWhenObscured = true
        setOnClickListener { stop() }
    }
    private val row = LinearLayout(ax).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(button, WRAP_CONTENT, MATCH_PARENT)
    }
    private val banner = SkydiveAnnouncement(ax, announcementMs)
    private val ink = SkydiveInk(ax)
    private val pointer = SkydivePointer(ax)
    private val topInset = wm.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
        WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
    private val layer = FrameLayout(ax).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clipChildren = false // The announcement draws a shadow outside its bounds.
        addView(ink, MATCH_PARENT, MATCH_PARENT)
        addView(pointer, MATCH_PARENT, MATCH_PARENT)
        addView(banner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { setMargins(dp(16), topInset + dp(50), dp(16), dp(48)) })
    }
    init {
        try {
            wm.addView(layer, layout(MATCH_PARENT, MATCH_PARENT, FLAG_NOT_TOUCHABLE))
            wm.addView(row, layout(WRAP_CONTENT, dp(48), FLAG_KEEP_SCREEN_ON).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = topInset
            })
        } catch (e: RuntimeException) {
            close()
            throw e
        }
    }

    fun connected(voice: Boolean) {
        button.stateDescription = ax.getString(if (voice) R.string.listening else R.string.working)
        connecting.visibility = View.GONE
        meter.start(voice)
        if (voice) pointer.greet(6_000)
    }

    fun level(bands: DoubleArray) = meter.level(bands)

    fun dismissGreeting() = pointer.dismissGreeting()

    fun announce(value: String) = banner.show(value).also { if (it) pointer.dismissGreeting() }

    fun draw(params: JSONObject, width: Int, height: Int): Boolean {
        if (!layer.isAttachedToWindow) return false
        if (params.optBoolean("clear")) {
            ink.clear()
            return true
        }
        return ink.add(params, width, height).also { if (it) pointer.dismissGreeting() }
    }

    fun point(x: Float, y: Float, press: Boolean, travelMs: Long = 100) {
        pointer.point(x, y, press, travelMs)
    }

    fun targetChanged(available: Boolean) {
        ink.clear()
        pointer.targetChanged(available)
        banner.dismiss()
    }

    fun showEndPill(message: String): Boolean {
        if (SkydiveWindows.instance !== ax || row.parent == null ||
            ax.getSystemService(android.app.KeyguardManager::class.java)!!.isKeyguardLocked ||
            !ax.getSystemService(android.os.PowerManager::class.java)!!.isInteractive) return false
        targetChanged(false)
        if (layer.parent != null) wm.removeViewImmediate(layer)
        button.setOnClickListener(null)
        button.isClickable = false
        button.isFocusable = false
        button.stateDescription = null
        button.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        button.contentDescription = message
        button.removeAllViews()
        val icon = ax.getDrawable(R.drawable.cursor)!!.apply { setBounds(0, 0, dp(18), dp(18)) }
        button.addView(TextView(ax).apply {
            text = message
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(7)
            setPadding(0, dp(8), 0, dp(8))
        }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        button.minimumHeight = dp(48)
        val params = row.layoutParams as WindowManager.LayoutParams
        params.flags = (params.flags and FLAG_KEEP_SCREEN_ON.inv()) or FLAG_NOT_TOUCHABLE
        params.height = WRAP_CONTENT
        params.title = "Joyride session end"
        wm.updateViewLayout(row, params)
        ax.keepEndPill(row, 5_000L)
        return true
    }

    override fun close() {
        targetChanged(false)
        for (view in listOf(layer, row)) {
            if (view.parent != null) wm.removeViewImmediate(view)
        }
    }
}

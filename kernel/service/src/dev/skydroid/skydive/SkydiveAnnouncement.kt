package dev.skydroid.skydive

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import dev.skydroid.R
import kotlin.math.roundToInt

/** A transient message. Replacing the text starts a fresh reading interval. */
internal class SkydiveAnnouncement(context: Context, private val durationMs: Long,
    private val besideCursor: Boolean = false) : LinearLayout(context) {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private val words = TextView(context).apply {
        maxLines = 5
        ellipsize = TextUtils.TruncateAt.END
        textSize = SkydiveBubble.TEXT_SIZE
        typeface = SkydiveBubble.typeface
        setTextColor(Color.WHITE)
        includeFontPadding = false
    }
    private val bubble = SkydiveBubble(resources.displayMetrics.density, words.paint)
    private var fading = false
    private val expiry = Runnable { if (besideCursor) fadeOut() else dismiss() }

    init {
        visibility = INVISIBLE
        gravity = Gravity.CENTER_VERTICAL
        background = bubble
        words.setLineSpacing(bubble.lineGap.toFloat(), 1f)
        if (!besideCursor) addView(ImageView(context).apply {
            setImageResource(R.drawable.cursor)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, dp(24), dp(24))
        addView(words, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            if (!besideCursor) marginStart = dp(8)
        })
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        bubble.fit(words.lineCount, height)
    }

    fun show(value: String): Boolean {
        if (!isAttachedToWindow || value.isBlank() || value.length > 8192) return false
        words.text = value.trim()
        removeCallbacks(expiry)
        if (visibility != VISIBLE) {
            visibility = VISIBLE
            if (!besideCursor) {
                alpha = 0f
                translationY = -dp(8).toFloat()
                animate().alpha(1f).translationY(0f).setDuration(140).start()
            }
        }
        postDelayed(expiry, durationMs)
        return true
    }

    fun fadeOut() {
        if (visibility != VISIBLE || fading) return
        fading = true
        removeCallbacks(expiry)
        animate().alpha(0f).setDuration(160).withEndAction { dismiss() }.start()
    }

    fun dismiss() {
        if (visibility != VISIBLE) return
        removeCallbacks(expiry)
        animate().cancel()
        visibility = INVISIBLE
        fading = false
        alpha = 1f
        words.text = null
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }
}

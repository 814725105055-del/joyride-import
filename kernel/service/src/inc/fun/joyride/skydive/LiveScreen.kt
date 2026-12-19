package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.view.Display
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * One screenshot as a small JPEG for Gemini, taken through the Accessibility service. Android needs no screen-sharing
 * dialog for this (the user already enabled Joyride Controls) and still refuses protected windows.
 */
internal object LiveScreen {
    const val MAX_EDGE = 768
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Joy-frame") }

    /** [done] runs on a worker thread with the JPEG and whether the screen is landscape, or null on failure. */
    fun capture(ax: AccessibilityService, done: (ByteArray?, Boolean) -> Unit) {
        try {
            ax.takeScreenshot(Display.DEFAULT_DISPLAY, ax.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(shot: AccessibilityService.ScreenshotResult) {
                    val buffer = shot.hardwareBuffer
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                    val soft = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                    hardware?.recycle()
                    buffer.close()
                    worker.execute {
                        if (soft == null) return@execute done(null, false)
                        val landscape = soft.width > soft.height
                        val jpeg = try { encode(soft) } catch (_: Exception) { null }
                        soft.recycle()
                        done(jpeg, landscape)
                    }
                }
                override fun onFailure(errorCode: Int) { worker.execute { done(null, false) } }
            })
        } catch (_: RuntimeException) {
            worker.execute { done(null, false) }
        }
    }

    private fun encode(bitmap: Bitmap): ByteArray? {
        val edge = maxOf(bitmap.width, bitmap.height)
        val scaled = if (edge <= MAX_EDGE) bitmap else {
            val ratio = MAX_EDGE.toFloat() / edge
            Bitmap.createScaledBitmap(bitmap, maxOf(1, Math.round(bitmap.width * ratio)),
                maxOf(1, Math.round(bitmap.height * ratio)), true)
        }
        try {
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)) return null
            return out.toByteArray().takeIf { it.isNotEmpty() && it.size <= 2_000_000 }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}

package dev.skydroid.skydive

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.skydroid.MainActivity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class OverlayTest {
    @Test fun bubblePaddingGrowsWithLargeTextAndKeepsTheOriginalMinimum() {
        val text = Paint().apply { typeface = SkydiveBubble.typeface }
        for ((size, side, height) in listOf(Triple(15, 12, 33), Triple(17, 12, 35), Triple(32, 23, 66))) {
            text.textSize = size.toFloat()
            val bubble = SkydiveBubble(1f, text)
            assertEquals(side, bubble.side)
            assertEquals(height, text.getFontMetricsInt(null) + bubble.top + bubble.bottom)
            bubble.fit(1, height)
            assertEquals(height / 2f, bubble.cornerRadius, .01f)
            bubble.fit(2, height + 36)
            assertTrue(bubble.cornerRadius < (height + 36) / 2f)
        }
    }

    @Test fun bubbleDrawsItsOutlineAndShadowOutsideTheTextBox() {
        val text = Paint().apply {
            typeface = SkydiveBubble.typeface
            textSize = 17f
        }
        val bubble = SkydiveBubble(1f, text)
        val height = text.getFontMetricsInt(null) + bubble.top + bubble.bottom
        assertEquals(35, height)
        assertEquals(12, bubble.side)
        assertEquals(0xf5111111.toInt(), bubble.paint.color)
        bubble.fit(1, height)
        bubble.setBounds(20, 20, 97, 20 + height)
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bubble.draw(Canvas(bitmap))
        // The outer edge is lighter than the fill, with a soft shadow offset below it.
        assertTrue(Color.red(bitmap.getPixel(19, 37)) > Color.red(bitmap.getPixel(20, 37)))
        val below = Color.alpha(bitmap.getPixel(58, 60))
        assertTrue(below in 1..64)
        assertTrue(below > Color.alpha(bitmap.getPixel(58, 14)))
        bitmap.recycle()
    }

    @Test fun voiceGreetingWaitsForJoyAndFadesOnTheFirstMove() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val driver = InstrumentationRegistry.getInstrumentation()
            val parked = CountDownLatch(1)
            val hidden = CountDownLatch(1)
            lateinit var pointer: SkydivePointer
            lateinit var greeting: SkydiveAnnouncement
            scenario.onActivity { activity ->
                pointer = SkydivePointer(activity)
                activity.addContentView(pointer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                pointer.greet(6_000)
                greeting = pointer.getChildAt(2) as SkydiveAnnouncement
                assertFalse(greeting.isShown)
                greeting.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    if (greeting.isShown && greeting.width > greeting.paddingLeft + greeting.paddingRight)
                        parked.countDown()
                }
                pointer.targetChanged(true)
            }
            assertTrue(parked.await(3, TimeUnit.SECONDS))
            // Joy keeps animating, so don't wait for ActivityScenario's idle check.
            driver.runOnMainSync {
                val cursor = pointer.getChildAt(1)
                val text = greeting.getChildAt(0) as TextView
                assertEquals("How can I help?", text.text.toString())
                assertEquals(Color.WHITE, text.currentTextColor)
                assertFalse(greeting.isClickable)
                assertTrue(greeting.left > 0 && greeting.right < cursor.x)
                assertTrue(greeting.top < cursor.y + cursor.height / 2 && greeting.bottom > cursor.y)
                val radius = (greeting.background as SkydiveBubble).cornerRadius
                if (text.lineCount == 1) assertEquals(greeting.height / 2f, radius, .01f)
                else assertTrue(radius < greeting.height / 2f)
                pointer.point(100f, 200f)
                pointer.point(100f, 200f, press = true)
                if (ValueAnimator.areAnimatorsEnabled()) assertTrue(greeting.isShown)
                greeting.postOnAnimation(object : Runnable {
                    override fun run() {
                        if (!greeting.isShown) hidden.countDown()
                        else if (greeting.isAttachedToWindow) greeting.postOnAnimation(this)
                    }
                })
            }
            assertTrue(hidden.await(3, TimeUnit.SECONDS))
            driver.runOnMainSync {
                assertFalse(greeting.isShown)
                pointer.targetChanged(false)
                assertEquals(0f, pointer.getChildAt(1).rotation, 0f)
                pointer.targetChanged(true)
                pointer.greet(6_000)
                assertFalse(greeting.isShown)
                assertEquals(3, pointer.childCount)
                pointer.targetChanged(false)
            }
        }
    }

    @Test fun cursorPivotsOnTheTouchAndFlipsAtScreenEdges() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val size = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
                for (x in listOf(10f, 790f)) for (y in listOf(10f, 790f)) {
                    val pointer = SkydivePointer(activity)
                    val cursor = pointer.getChildAt(1)
                    // A first move can arrive before WindowManager has laid out the overlay.
                    pointer.targetChanged(true)
                    pointer.point(x, y)
                    pointer.measure(size, size)
                    pointer.layout(0, 0, 800, 800)
                    assertEquals(x, cursor.x + cursor.pivotX, .001f)
                    assertEquals(y, cursor.y + cursor.pivotY, .001f)
                    assertEquals(x > 400, cursor.scaleX < 0)
                    assertEquals(y > 400, cursor.scaleY < 0)
                    assertEquals(1f, cursor.alpha, 0f)
                    pointer.targetChanged(false)
                    assertEquals(0f, cursor.alpha, 0f)
                }
            }
        }
    }

    @Test fun cursorGlidesThroughAnImmediateTapAndOnlyShowsOnEligibleWindows() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val laidOut = CountDownLatch(1)
            val arrived = CountDownLatch(1)
            lateinit var pointer: SkydivePointer
            scenario.onActivity { activity ->
                pointer = SkydivePointer(activity)
                assertEquals(0f, pointer.getChildAt(1).alpha, 0f)
                pointer.targetChanged(true)
                pointer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> laidOut.countDown() }
                activity.addContentView(pointer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
            assertTrue(laidOut.await(3, TimeUnit.SECONDS))
            val x = 80f
            val y = 210f
            scenario.onActivity {
                val cursor = pointer.getChildAt(1)
                assertEquals(1f, cursor.alpha, 0f)
                pointer.point(x, y)
                pointer.point(x, y, press = true)
                if (ValueAnimator.areAnimatorsEnabled()) assertTrue(cursor.x + cursor.pivotX > x)
                cursor.postOnAnimation(object : Runnable {
                    override fun run() {
                        if (abs(cursor.x + cursor.pivotX - x) < .001f &&
                            abs(cursor.y + cursor.pivotY - y) < .001f) arrived.countDown()
                        else if (cursor.isAttachedToWindow) cursor.postOnAnimation(this)
                    }
                })
            }
            assertTrue(arrived.await(3, TimeUnit.SECONDS))
            scenario.onActivity {
                val cursor = pointer.getChildAt(1)
                pointer.targetChanged(true)
                assertEquals(1f, cursor.alpha, 0f)
                pointer.targetChanged(false)
                pointer.point(25f, 30f)
                assertEquals(0f, cursor.alpha, 0f)
                pointer.targetChanged(true)
                assertEquals(1f, cursor.alpha, 0f)
                assertEquals(x, cursor.x + cursor.pivotX, .001f)
                assertEquals(y, cursor.y + cursor.pivotY, .001f)
            }
        }
    }

    @Test fun inkUsesTheEntireCapturedFrameIncludingSystemBars() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val bounds = activity.windowManager.maximumWindowMetrics.bounds
                val w = bounds.width()
                val h = bounds.height()
                val pictureHeight = (540.0 * h / w / 2).toInt() * 2
                val ink = SkydiveInk(activity)
                ink.layout(0, 0, w, h)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val points = listOf(25 to pictureHeight/4, 270 to pictureHeight/2, 514 to pictureHeight-16)
                for ((x, y) in points) {
                    assertTrue(ink.add(JSONObject("""{"xy":[$x,$y],"size":4,"color":"blue"}"""), 540, pictureHeight))
                }
                ink.draw(canvas)
                for ((x, y) in points) {
                    assertEquals(0xff347aff.toInt(), bitmap.getPixel(x * w / 540, y * h / pictureHeight))
                }
                ink.clear()
                bitmap.recycle()
            }
        }
    }

    @Test fun announcementWrapsUpdatesAndClears() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val laidOut = CountDownLatch(1)
            lateinit var banner: SkydiveAnnouncement
            scenario.onActivity { activity ->
                banner = SkydiveAnnouncement(activity, 6500)
                activity.addContentView(banner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                banner.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> laidOut.countDown() }
                assertFalse(banner.show(" "))
                assertTrue(banner.show("Stopwatch ready"))
                assertTrue(banner.show("Tap Start to begin. ".repeat(25)))
            }
            assertTrue(laidOut.await(3, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                val words = banner.getChildAt(1) as TextView
                assertTrue(banner.isShown)
                assertTrue(banner.width in 1..activity.window.decorView.width)
                assertTrue(words.lineCount in 2..5)
                assertTrue(words.text.startsWith("Tap Start"))
                assertTrue((banner.background as SkydiveBubble).cornerRadius < banner.height / 2f)
                assertFalse(banner.isFocusable)
                assertFalse(banner.isClickable)
                banner.dismiss()
                assertEquals(View.INVISIBLE, banner.visibility)
                assertEquals("", words.text.toString())
            }
        }
    }
}

package com.autosprite.auto_sprite

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityEvent
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class AutoClickAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AutoClickService"
        var instance: AutoClickAccessibilityService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val clickPoints = mutableListOf<ClickPoint>()
    private val clickRunnables = mutableMapOf<String, Runnable>()
    private var isClicking = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() { stopAllClicking() }

    override fun onDestroy() {
        super.onDestroy()
        stopAllClicking()
        instance = null
    }

    fun updateClickPoints(json: String) {
        synchronized(clickPoints) {
            clickPoints.clear()
            val list = Gson().fromJson<List<ClickPoint>>(json, object : TypeToken<List<ClickPoint>>() {}.type)
            clickPoints.addAll(list)
        }
    }

    fun startClicking() {
        if (isClicking) return
        isClicking = true
        scheduleClicks()
    }

    fun stopAllClicking() {
        isClicking = false
        for ((_, runnable) in clickRunnables) handler.removeCallbacks(runnable)
        clickRunnables.clear()
    }

    private fun scheduleClicks() {
        synchronized(clickPoints) {
            for (point in clickPoints) {
                if (!point.enabled) continue
                val runnable = object : Runnable {
                    override fun run() {
                        if (!isClicking || !point.enabled) return
                        performClick(point)
                        handler.postDelayed(this, point.intervalMs)
                    }
                }
                clickRunnables[point.id] = runnable
                handler.postDelayed(runnable, point.intervalMs)
            }
        }
    }

    fun togglePoint(pointId: String, enabled: Boolean) {
        synchronized(clickPoints) {
            val point = clickPoints.find { it.id == pointId } ?: return
            point.enabled = enabled
            if (isClicking) {
                clickRunnables[pointId]?.let { handler.removeCallbacks(it) }
                clickRunnables.remove(pointId)
                if (enabled) {
                    val runnable = object : Runnable {
                        override fun run() {
                            if (!isClicking || !point.enabled) return
                            performClick(point)
                            handler.postDelayed(this, point.intervalMs)
                        }
                    }
                    clickRunnables[pointId] = runnable
                    handler.postDelayed(runnable, point.intervalMs)
                }
            }
        }
    }

    private fun performClick(point: ClickPoint) {
        val duration = point.pressDurationMs.coerceIn(10, 5000)
        showClickFeedback(point.x, point.y, duration)
        val path = Path()
        path.moveTo(point.x, point.y)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        dispatchGesture(gesture, null, null)
    }

    /** Show a brief visual indicator at the click position. */
    private fun showClickFeedback(x: Float, y: Float, durationMs: Long) {
        val wm = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        val density = resources.displayMetrics.density
        val dotSize = (16 * density).toInt()

        val dot = View(this).apply {
            setBackgroundColor(0x664CAF50.toInt())
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
            // Start small, animate in
            scaleX = 0.5f; scaleY = 0.5f; alpha = 0.8f
            animate().scaleX(2.0f).scaleY(2.0f).alpha(0.0f)
                .setDuration(durationMs.coerceIn(100, 2000))
                .withEndAction {
                    try { wm.removeView(this) } catch (_: Exception) {}
                }
                .start()
        }

        val params = android.view.WindowManager.LayoutParams(
            dotSize, dotSize,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = (x - dotSize / 2).toInt()
            this.y = (y - dotSize / 2).toInt()
        }

        try { wm.addView(dot, params) } catch (_: Exception) {}
    }
}

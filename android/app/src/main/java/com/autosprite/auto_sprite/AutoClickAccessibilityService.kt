package com.autosprite.auto_sprite

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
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
                        performClick(point.x, point.y)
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
                            performClick(point.x, point.y)
                            handler.postDelayed(this, point.intervalMs)
                        }
                    }
                    clickRunnables[pointId] = runnable
                    handler.postDelayed(runnable, point.intervalMs)
                }
            }
        }
    }

    private fun performClick(x: Float, y: Float) {
        val path = Path()
        path.moveTo(x, y)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        dispatchGesture(gesture, null, null)
    }
}

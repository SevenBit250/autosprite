package com.autosprite.auto_sprite

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class FloatingWindowService : Service() {

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "autosprite_floating"
        private const val NOTIFICATION_ID = 1
        var isShowing = false
    }

    private var windowManager: android.view.WindowManager? = null
    private var floatingView: View? = null
    private var isExpanded = true
    private var isClicking = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "SHOW" -> showFloatingWindow()
            "HIDE" -> hideFloatingWindow()
            "STOP_SELF" -> { hideFloatingWindow(); stopSelf() }
            "UPDATE_POINTS" -> {
                val json = intent.getStringExtra("points") ?: "[]"
                if (floatingView == null) showFloatingWindow()
                updateFloatingPoints(json)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() { hideFloatingWindow(); super.onDestroy() }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(NOTIFICATION_CHANNEL_ID, "\u6d6e\u7a97\u670d\u52a1", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startForeground() {
        val pendingIntent = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPendingIntent = PendingIntent.getService(this, 1,
            Intent(this, FloatingWindowService::class.java).apply { action = "STOP_SELF" },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("AutoSprite \u6b63\u5728\u8fd0\u884c")
            .setContentText("\u70b9\u51fb\u7ba1\u7406\u81ea\u52a8\u70b9\u51fb\u8bbe\u7f6e")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "\u505c\u6b62", stopPendingIntent)
            .setOngoing(true).build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun showFloatingWindow() {
        if (floatingView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        floatingView = createFloatingView()
        val params = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 100; y = 200 }
        windowManager?.addView(floatingView, params)
        setupDrag(floatingView!!, params)
        isShowing = true
    }

    private fun hideFloatingWindow() {
        if (floatingView != null) { try { windowManager?.removeView(floatingView) } catch (_: Exception) {}; floatingView = null; isShowing = false }
    }

    private fun createFloatingView(): View {
        val density = resources.displayMetrics.density
        val pad = (10 * density).toInt()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xF0222222.toInt()); setPadding(pad, pad, pad, pad) }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = "AutoSprite"; setTextColor(0xFFFFFFFF.toInt()); textSize = 13f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
        header.addView(ImageButton(this).apply {
            setImageResource(android.R.drawable.arrow_up_float); setBackgroundColor(0x00000000); setPadding(4, 4, 4, 4)
            setOnClickListener { toggleExpand() }
        })
        val masterBtn = Button(this).apply {
            text = "\u5f00\u59cb"; setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xFF4CAF50.toInt()); setPadding(14, 2, 14, 2); textSize = 12f
            setOnClickListener {
                isClicking = !isClicking
                text = if (isClicking) "\u505c\u6b62" else "\u5f00\u59cb"
                setBackgroundColor(if (isClicking) 0xFFF44336.toInt() else 0xFF4CAF50.toInt())
                if (isClicking) AutoClickAccessibilityService.instance?.startClicking()
                else AutoClickAccessibilityService.instance?.stopAllClicking()
            }
        }
        header.addView(masterBtn)
        container.addView(header)

        val pointsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "points_container" }
        container.addView(pointsContainer)
        return container
    }

    fun updateFloatingPoints(json: String) {
        val container = floatingView?.findViewWithTag<LinearLayout>("points_container") ?: return
        container.removeAllViews()
        val arr = Gson().fromJson<List<ClickPoint>>(json, object : TypeToken<List<ClickPoint>>() {}.type)
        val density = resources.displayMetrics.density
        for ((i, point) in arr.withIndex()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, (3 * density).toInt(), 0, (3 * density).toInt()) }
            row.addView(TextView(this).apply { text = point.label.ifEmpty { "\u70b9\u4f4d " }; setTextColor(0xFFFFFFFF.toInt()); textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
            row.addView(TextView(this).apply { text = "ms"; setTextColor(0xFFAAAAAA.toInt()); textSize = 10f; setPadding(6, 0, 6, 0) })
            row.addView(Button(this).apply {
                text = if (point.enabled) "\u5f00" else "\u5173"
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(if (point.enabled) 0xFF4CAF50.toInt() else 0xFF666666.toInt())
                setPadding(10, 1, 10, 1); textSize = 10f
                setOnClickListener {
                    val newState = text.toString() == "\u5173"
                    AutoClickAccessibilityService.instance?.togglePoint(point.id, newState)
                    text = if (newState) "\u5f00" else "\u5173"
                    setBackgroundColor(if (newState) 0xFF4CAF50.toInt() else 0xFF666666.toInt())
                }
            })
            container.addView(row)
        }
    }

    private fun toggleExpand() {
        val c = floatingView?.findViewWithTag<LinearLayout>("points_container") ?: return
        isExpanded = !isExpanded
        c.visibility = if (isExpanded) View.VISIBLE else View.GONE
    }

    private fun setupDrag(view: View, params: android.view.WindowManager.LayoutParams) {
        var ix = 0; var iy = 0; var itx = 0f; var ity = 0f; var dragging = false
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { ix = params.x; iy = params.y; itx = event.rawX; ity = event.rawY; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - itx; val dy = event.rawY - ity
                    if (dx * dx + dy * dy > 100) dragging = true
                    if (dragging) { params.x = ix + dx.toInt(); params.y = iy + dy.toInt(); windowManager?.updateViewLayout(v, params) }
                }
                MotionEvent.ACTION_UP -> { if (!dragging) v.performClick() }
            }
            dragging
        }
    }
}

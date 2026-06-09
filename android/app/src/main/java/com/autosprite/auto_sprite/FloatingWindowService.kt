package com.autosprite.auto_sprite

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.inputmethod.InputMethodManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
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
    private var isClicking = false
    private var isEditMode = false

    // Edit mode state
    private var editOverlay: View? = null
    private val editMarkers = mutableListOf<View>()
    private var editSettingsPopup: View? = null
    private var editingPoints = mutableListOf<ClickPoint>()

    // Pick mode state (add point from floating window)
    private var pickOverlay: View? = null
    private var pickCrosshair: View? = null
    private var pickCoordText: TextView? = null
    private var pickCurrentX = 0f
    private var pickCurrentY = 0f
    private var pickHasPosition = false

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
            "STOP_SELF" -> { hideFloatingWindow(); cleanupEditMode(); stopSelf() }
            "UPDATE_POINTS" -> {
                val json = intent.getStringExtra("points") ?: "[]"
                if (isEditMode) {
                    editingPoints = Gson().fromJson(json, object : TypeToken<List<ClickPoint>>() {}.type)
                    refreshEditMarkers()
                } else {
                    AutoClickAccessibilityService.instance?.updateClickPoints(json)
                }
                if (floatingView == null) showFloatingWindow()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() { hideFloatingWindow(); cleanupEditMode(); super.onDestroy() }

    // ── Notification ──────────────────────────────────────────

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID, "浮窗服务", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startForeground() {
        val pendingIntent = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPendingIntent = PendingIntent.getService(this, 1,
            Intent(this, FloatingWindowService::class.java).apply { action = "STOP_SELF" },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("AutoSprite 正在运行")
            .setContentText("点击管理自动点击设置")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopPendingIntent)
            .setOngoing(true).build()
        startForeground(NOTIFICATION_ID, notification)
    }

    // ── Floating window ───────────────────────────────────────

    private fun showFloatingWindow() {
        if (floatingView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        floatingView = createFloatingView()
        val params = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 100; y = 200 }
        windowManager?.addView(floatingView, params)
        setupDrag(floatingView!!, params)
        isShowing = true
    }

    private fun hideFloatingWindow() {
        if (floatingView != null) {
            try { windowManager?.removeView(floatingView) } catch (_: Exception) {}
            floatingView = null
            isShowing = false
        }
    }

    private fun createFloatingView(): View {
        val density = resources.displayMetrics.density
        val pad = (8 * density).toInt()
        val btnSize = (36 * density).toInt()
        val iconPadding = (6 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xCC222222.toInt())
            setPadding(pad, pad, pad, pad)
        }
        // Rounded corners
        container.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 12f * density)
            }
        }
        container.clipToOutline = true

        // Drag handle — small app icon
        val dragHandle = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            val sz = (18 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (4 * density).toInt()
            }
            alpha = 0.6f
        }
        container.addView(dragHandle)

        // Start / Stop button
        val btnPlay = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_media_play)
            setBackgroundColor(0x00000000)
            setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { gravity = Gravity.CENTER_HORIZONTAL }
            setOnClickListener {
                isClicking = !isClicking
                if (isClicking) {
                    // Reload points for current screen orientation before starting
                    val pts = ClickPointStorage.load(this@FloatingWindowService)
                    val json = ClickPointStorage.toJson(pts)
                    AutoClickAccessibilityService.instance?.updateClickPoints(json)
                    setImageResource(android.R.drawable.ic_media_pause)
                    imageTintList = android.content.res.ColorStateList.valueOf(0xFFF44336.toInt())
                    AutoClickAccessibilityService.instance?.startClicking()
                } else {
                    setImageResource(android.R.drawable.ic_media_play)
                    imageTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())
                    AutoClickAccessibilityService.instance?.stopAllClicking()
                }
            }
        }
        container.addView(btnPlay)

        // Add point button — enter pick mode (in-place overlay, no app switch)
        val btnAdd = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_input_add)
            setBackgroundColor(0x00000000)
            setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { gravity = Gravity.CENTER_HORIZONTAL }
            setOnClickListener { enterPickMode() }
        }
        container.addView(btnAdd)

        // Edit mode button
        val btnEdit = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_edit)
            setBackgroundColor(0x00000000)
            setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply { gravity = Gravity.CENTER_HORIZONTAL }
            setOnClickListener {
                if (isEditMode) exitEditMode() else enterEditMode()
            }
        }
        container.addView(btnEdit)

        container.tag = mapOf("play" to btnPlay, "edit" to btnEdit)
        return container
    }

    private fun setupDrag(view: View, params: android.view.WindowManager.LayoutParams) {
        var ix = 0; var iy = 0; var itx = 0f; var ity = 0f; var dragging = false
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    ix = params.x; iy = params.y; itx = event.rawX; ity = event.rawY; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - itx; val dy = event.rawY - ity
                    if (dx * dx + dy * dy > 100) dragging = true
                    if (dragging) {
                        params.x = ix + dx.toInt(); params.y = iy + dy.toInt()
                        windowManager?.updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> { if (!dragging) v.performClick() }
            }
            dragging
        }
    }

    // ── Pick mode (add point overlay) ─────────────────────────

    private fun enterPickMode() {
        hideFloatingWindow()
        showPickOverlay()
    }

    private fun showPickOverlay() {
        val density = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(0xCC000000.toInt()) }

        // Hint text (centered)
        val hintLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            id = View.generateViewId()
        }
        hintLayout.addView(ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_mylocation)
            setPadding(0, 0, 0, (12 * density).toInt())
            imageTintList = android.content.res.ColorStateList.valueOf(0xBBFFFFFF.toInt())
        })
        hintLayout.addView(TextView(this).apply {
            text = "触摸屏幕选择点击位置"
            setTextColor(0xBBFFFFFF.toInt()); textSize = 16f
        })
        hintLayout.addView(TextView(this).apply {
            text = "按住拖动可调整位置"
            setTextColor(0x88FFFFFF.toInt()); textSize = 13f
            setPadding(0, (4 * density).toInt(), 0, 0)
        })
        root.addView(hintLayout)

        // Crosshair marker — INVISIBLE so always measured, positioned via setX/setY
        val crosshairLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.INVISIBLE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = 0
                topMargin = 0
            }
        }
        crosshairLayout.addView(TextView(this).apply {
            text = "新点位"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 12f
            setPadding((12 * density).toInt(), (4 * density).toInt(), (12 * density).toInt(), (4 * density).toInt())
            setBackgroundColor(0xCC333333.toInt())
        })
        val crosshairDot = View(this).apply {
            setBackgroundResource(R.drawable.bg_crosshair)
            val sz = (48 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
        }
        crosshairLayout.addView(crosshairDot)
        val coordTv = TextView(this).apply {
            setTextColor(0xBBFFFFFF.toInt()); textSize = 10f
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        crosshairLayout.addView(coordTv)
        pickCoordText = coordTv
        pickCrosshair = crosshairLayout
        root.addView(crosshairLayout)

        // Top bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * density).toInt(), (16 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        topBar.addView(TextView(this).apply {
            text = "选择点击位置"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(Button(this).apply {
            text = "取消"; setTextColor(0xFFAAAAAA.toInt())
            setBackgroundColor(0x00000000)
            setOnClickListener { exitPickMode(cancelled = true) }
        })
        topBar.addView(Button(this).apply {
            text = "确认"; setTextColor(0xFF4CAF50.toInt())
            setBackgroundColor(0x00000000)
            setOnClickListener { confirmPickPosition() }
        })
        root.addView(topBar)

        // Bottom hint
        val bottomHint = TextView(this).apply {
            text = "拖动调整位置 · 点击右上角 ✓ 确认"
            setTextColor(0x77FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
            setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (32 * density).toInt())
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            visibility = View.GONE; id = View.generateViewId()
        }
        root.addView(bottomHint)

        // Touch handling
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    showPickPosition(event.x, event.y)
                    hintLayout.visibility = View.GONE
                    bottomHint.visibility = View.VISIBLE
                    true
                }
                MotionEvent.ACTION_MOVE -> { showPickPosition(event.x, event.y); true }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }

        pickOverlay = root
        val params = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        windowManager?.addView(root, params)
    }

    private fun showPickPosition(x: Float, y: Float) {
        pickCurrentX = x; pickCurrentY = y; pickHasPosition = true
        pickCrosshair?.visibility = View.VISIBLE
        pickCoordText?.text = "(" + x.toInt() + ", " + y.toInt() + ")"
        pickCrosshair?.let { marker ->
            marker.x = x - marker.width / 2f
            marker.y = y - marker.height / 2f
        }
    }

    private fun confirmPickPosition() {
        if (!pickHasPosition) return
        val points = ClickPointStorage.load(this).toMutableList()
        points.add(ClickPoint(x = pickCurrentX, y = pickCurrentY, label = "点位 " + (points.size + 1)))
        ClickPointStorage.save(this, points)
        val json = ClickPointStorage.toJson(points)
        AutoClickAccessibilityService.instance?.updateClickPoints(json)
        exitPickMode(cancelled = false)
    }

    private fun exitPickMode(cancelled: Boolean) {
        pickOverlay?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        pickOverlay = null
        pickCrosshair = null
        pickCoordText = null
        pickHasPosition = false
        showFloatingWindow()
    }

    // ── Edit mode ─────────────────────────────────────────────

    private fun enterEditMode() {
        isEditMode = true

        // Load points for editing
        editingPoints = ClickPointStorage.load(this).toMutableList()

        // Update edit button tint (captured before hiding)
        val tag = floatingView?.tag as? Map<*, *>
        val btnEdit = tag?.get("edit") as? ImageButton
        btnEdit?.imageTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())

        hideFloatingWindow()

        val density = resources.displayMetrics.density

        // Visual overlay (non-touchable)
        val overlay = LinearLayout(this).apply {
            setBackgroundColor(0x11000000.toInt())
        }
        editOverlay = overlay
        val overlayParams = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        windowManager?.addView(overlay, overlayParams)

        // Create touchable markers for each point
        val markerSize = (44 * density).toInt()

        for ((index, point) in editingPoints.withIndex()) {
            createEditMarker(point, index, markerSize, density)
        }

        // Exit edit button
        val exitBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setBackgroundColor(0xCC333333.toInt())
            val p = (8 * density).toInt()
            setPadding(p, p, p, p)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(
                (40 * density).toInt(), (40 * density).toInt()
            )
            setOnClickListener { exitEditMode() }
        }
        val exitParams = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = (16 * density).toInt()
            y = (16 * density).toInt()
        }
        windowManager?.addView(exitBtn, exitParams)
        editMarkers.add(exitBtn)
    }

    private fun createEditMarker(point: ClickPoint, index: Int, markerSize: Int, density: Float) {
        val marker = ImageView(this).apply {
            setImageResource(R.drawable.bg_dot)
            val innerPad = (13 * density).toInt()
            setPadding(innerPad, innerPad, innerPad, innerPad)
            imageTintList = if (point.enabled)
                android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())
            else
                android.content.res.ColorStateList.valueOf(0xFF888888.toInt())
            tag = index
            setOnClickListener { showEditSettingsPopup(point, this) }
        }

        var dragStartX = 0f
        var dragStartY = 0f
        var dragging = false

        marker.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - dragStartX
                    val dy = event.rawY - dragStartY
                    if (dx * dx + dy * dy > 100) dragging = true
                    if (dragging) {
                        val lp = v.layoutParams as android.view.WindowManager.LayoutParams
                        lp.x = (point.x - markerSize / 2f + dx).toInt()
                        lp.y = (point.y - markerSize / 2f + dy).toInt()
                        windowManager?.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        val lp = v.layoutParams as android.view.WindowManager.LayoutParams
                        point.x = lp.x + markerSize / 2f
                        point.y = lp.y + markerSize / 2f
                        dragging = false
                    } else {
                        v.performClick()
                    }
                    true
                }
                else -> false
            }
        }

        val markerParams = android.view.WindowManager.LayoutParams(
            markerSize, markerSize,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (point.x - markerSize / 2f).toInt()
            y = (point.y - markerSize / 2f).toInt()
        }
        windowManager?.addView(marker, markerParams)
        editMarkers.add(marker)
    }

    private fun exitEditMode() {
        cleanupEditMode()

        // Save and sync
        ClickPointStorage.save(this, editingPoints)
        val json = ClickPointStorage.toJson(editingPoints)
        AutoClickAccessibilityService.instance?.updateClickPoints(json)

        showFloatingWindow()
    }

    /** Clean up edit mode windows without saving or showing floating window */
    private fun cleanupEditMode() {
        isEditMode = false
        dismissEditSettingsPopup()
        for (marker in editMarkers) {
            try { windowManager?.removeView(marker) } catch (_: Exception) {}
        }
        editMarkers.clear()
        try { editOverlay?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        editOverlay = null
    }

    private fun refreshEditMarkers() {
        if (!isEditMode) return
        // Remove old markers (keep exit button)
        dismissEditSettingsPopup()
        val toRemove = editMarkers.toList()
        for (marker in toRemove) {
            try { windowManager?.removeView(marker) } catch (_: Exception) {}
        }
        editMarkers.clear()

        val density = resources.displayMetrics.density
        val markerSize = (44 * density).toInt()
        for ((index, point) in editingPoints.withIndex()) {
            createEditMarker(point, index, markerSize, density)
        }

        // Re-add exit button
        val exitBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setBackgroundColor(0xCC333333.toInt())
            val p = (8 * density).toInt()
            setPadding(p, p, p, p)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(
                (40 * density).toInt(), (40 * density).toInt()
            )
            setOnClickListener { exitEditMode() }
        }
        val exitParams = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = (16 * density).toInt()
            y = (16 * density).toInt()
        }
        windowManager?.addView(exitBtn, exitParams)
        editMarkers.add(exitBtn)
    }

    // ── Edit settings popup ───────────────────────────────────

    private fun showEditSettingsPopup(point: ClickPoint, anchorMarker: View) {
        dismissEditSettingsPopup()

        val density = resources.displayMetrics.density
        val pad = (10 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF0222222.toInt())
            setPadding(pad, pad, pad, pad)
        }

        val labelEdit = android.widget.EditText(this).apply {
            setText(point.label)
            setTextColor(0xFFFFFFFF.toInt())
            setSingleLine()
            textSize = 12f
            setHint("名称")
            setHintTextColor(0x88888888.toInt())
        }
        container.addView(labelEdit)

        val intervalRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val intervalEdit = android.widget.EditText(this).apply {
            setText(point.intervalMs.toString())
            setTextColor(0xFFFFFFFF.toInt())
            setSingleLine()
            textSize = 12f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        intervalRow.addView(intervalEdit)
        intervalRow.addView(android.widget.TextView(this).apply {
            text = "ms"; setTextColor(0xFFAAAAAA.toInt()); textSize = 11f
            setPadding((4 * density).toInt(), 0, 0, 0)
        })
        container.addView(intervalRow)

        // Press duration
        val pressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        val pressEdit = android.widget.EditText(this).apply {
            setText(point.pressDurationMs.toString())
            setTextColor(0xFFFFFFFF.toInt())
            setSingleLine()
            textSize = 12f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        pressRow.addView(pressEdit)
        pressRow.addView(android.widget.TextView(this).apply {
            text = "ms 按压"; setTextColor(0xFFAAAAAA.toInt()); textSize = 11f
            setPadding((4 * density).toInt(), 0, 0, 0)
        })
        container.addView(pressRow)

        // Buttons row
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (6 * density).toInt(), 0, 0)
        }
        btnRow.addView(android.widget.Button(this).apply {
            text = "删除"; setTextColor(0xFFF44336.toInt()); setBackgroundColor(0x00000000)
            textSize = 11f; setPadding(0, 0, (8 * density).toInt(), 0)
            setOnClickListener {
                editingPoints.removeAll { it.id == point.id }
                ClickPointStorage.save(this@FloatingWindowService, editingPoints)
                val json = ClickPointStorage.toJson(editingPoints)
                AutoClickAccessibilityService.instance?.updateClickPoints(json)
                dismissEditSettingsPopup()
                refreshEditMarkers()
            }
        })
        btnRow.addView(android.widget.Button(this).apply {
            text = "保存"; setTextColor(0xFF4CAF50.toInt()); setBackgroundColor(0x00000000)
            textSize = 11f
            setOnClickListener {
                point.label = labelEdit.text.toString()
                point.intervalMs = intervalEdit.text.toString().toLongOrNull()?.coerceIn(50, 60000) ?: 500
                point.pressDurationMs = pressEdit.text.toString().toLongOrNull()?.coerceIn(10, 5000) ?: 100
                ClickPointStorage.save(this@FloatingWindowService, editingPoints)
                val json = ClickPointStorage.toJson(editingPoints)
                AutoClickAccessibilityService.instance?.updateClickPoints(json)
                dismissEditSettingsPopup()
                refreshEditMarkers()
            }
        })
        container.addView(btnRow)

        editSettingsPopup = container

        val anchorParams = anchorMarker.layoutParams as android.view.WindowManager.LayoutParams
        // Use FLAG_NOT_TOUCH_MODAL so EditText can gain focus for keyboard input,
        // but touches outside the popup still pass through to underlying windows.
        val popupParams = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.WRAP_CONTENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = anchorParams.x
            y = anchorParams.y + (30 * density).toInt()
            softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        windowManager?.addView(container, popupParams)

        // Auto-show keyboard for the first EditText
        container.post {
            labelEdit.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(labelEdit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun dismissEditSettingsPopup() {
        editSettingsPopup?.let {
            // Hide keyboard first
            try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(it.windowToken, 0)
            } catch (_: Exception) {}
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        editSettingsPopup = null
    }
}

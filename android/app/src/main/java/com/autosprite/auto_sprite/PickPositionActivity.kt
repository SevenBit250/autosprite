package com.autosprite.auto_sprite

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class PickPositionActivity : AppCompatActivity() {

    private var currentX = 0f
    private var currentY = 0f
    private var hasPosition = false
    private var editIndex = -1
    private var standalone = false
    private val existingPoints = mutableListOf<ClickPoint>()

    private lateinit var marker: View
    private lateinit var coordText: TextView
    private lateinit var labelBubble: TextView
    private lateinit var markerContainer: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editIndex = intent.getIntExtra("edit_index", -1)
        standalone = intent.getBooleanExtra("standalone", false)

        val json = intent.getStringExtra("points_json") ?: "[]"
        try { existingPoints.addAll(Gson().fromJson(json, object : TypeToken<List<ClickPoint>>() {}.type)) } catch (_: Exception) {}

        // Draw behind system bars so touch coordinates are absolute screen coords
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = 0x88000000.toInt()
        window.navigationBarColor = 0x88000000.toInt()

        val root = FrameLayout(this).apply { setBackgroundColor(0xCC000000.toInt()) }

        // Hint text
        val hintLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        val hintIcon = ImageView(this).apply { setImageResource(android.R.drawable.ic_menu_mylocation); setPadding(0, 0, 0, 24) }
        val hintTitle = TextView(this).apply { text = "触摸屏幕选择点击位置"; setTextColor(0xBBFFFFFF.toInt()); textSize = 16f }
        val hintSub = TextView(this).apply { text = "按住拖动可调整位置"; setTextColor(0x88FFFFFF.toInt()); textSize = 13f; setPadding(0, 8, 0, 0) }
        hintLayout.addView(hintIcon); hintLayout.addView(hintTitle); hintLayout.addView(hintSub)
        hintLayout.id = View.generateViewId()
        root.addView(hintLayout)

        // Marker container for existing points + current
        markerContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        root.addView(markerContainer)

        // Current position marker — INVISIBLE so view is always measured.
        // Layout at (0,0) with WRAP_CONTENT; actual position set via setX/setY.
        val markerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.INVISIBLE; id = View.generateViewId()
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = 0
                topMargin = 0
            }
        }
        labelBubble = TextView(this).apply {
            text = if (editIndex >= 0) existingPoints[editIndex].label else "新点位"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 12f; setPadding(12, 4, 12, 4)
            setBackgroundResource(R.drawable.bg_label_bubble)
        }
        val crosshair = View(this).apply {
            setBackgroundResource(R.drawable.bg_crosshair)
            val size = (48 * resources.displayMetrics.density).toInt()
            layoutParams = FrameLayout.LayoutParams(size, size)
        }
        coordText = TextView(this).apply {
            setTextColor(0xBBFFFFFF.toInt()); textSize = 10f; setPadding(0, 4, 0, 0)
        }
        markerLayout.addView(labelBubble); markerLayout.addView(crosshair); markerLayout.addView(coordText)
        marker = markerLayout
        markerContainer.addView(markerLayout)

        // Top bar with cancel/confirm
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 16, 16, 8)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        topBar.addView(TextView(this).apply {
            text = if (editIndex >= 0) "调整点击位置" else "选择点击位置"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 18f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(android.widget.Button(this).apply {
            text = "取消"; setTextColor(0xFFAAAAAA.toInt()); setBackgroundColor(0x00000000)
            setOnClickListener {
                if (standalone) {
                    startService(Intent(this@PickPositionActivity, FloatingWindowService::class.java).apply { action = "SHOW" })
                }
                setResult(RESULT_CANCELED); finish()
            }
        })
        topBar.addView(android.widget.Button(this).apply {
            text = "确认"; setTextColor(0xFF4CAF50.toInt()); setBackgroundColor(0x00000000)
            setOnClickListener { confirmPosition() }
        })
        root.addView(topBar)

        // Bottom hint
        val bottomHint = TextView(this).apply {
            text = "拖动调整位置 · 点击右上角 ✓ 确认"
            setTextColor(0x77FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
            setPadding(16, 8, 16, 32)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            visibility = View.GONE; id = View.generateViewId()
        }
        root.addView(bottomHint)

        // Touch handling — use x/y (view-relative) not rawX/rawY (screen-absolute)
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    showPosition(event.x, event.y)
                    findViewById<View>(hintLayout.id)?.visibility = View.GONE
                    findViewById<View>(bottomHint.id)?.visibility = View.VISIBLE
                    true
                }
                MotionEvent.ACTION_MOVE -> { showPosition(event.x, event.y); true }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }

        setContentView(root)

        // Show initial position for edit mode (marker is already measured since INVISIBLE)
        if (editIndex >= 0) {
            currentX = intent.getFloatExtra("x", 0f)
            currentY = intent.getFloatExtra("y", 0f)
            hasPosition = true
            hintLayout.visibility = View.GONE
            bottomHint.visibility = View.VISIBLE
            // post to ensure layout is complete before positioning
            root.post { showPosition(currentX, currentY) }
        }
    }

    private fun showPosition(x: Float, y: Float) {
        currentX = x; currentY = y; hasPosition = true
        marker.visibility = View.VISIBLE
        coordText.text = "(" + x.toInt() + ", " + y.toInt() + ")"
        // Use setX/setY (translation-based) instead of layout margins.
        // Margins go through requestLayout() which is async and can conflict
        // with touch event timing. Translation applies instantly on next draw.
        marker.x = x - marker.width / 2f
        marker.y = y - marker.height
    }

    private fun confirmPosition() {
        if (!hasPosition) return
        if (standalone) {
            // Direct save to SharedPreferences + sync to FloatingWindowService
            val points = ClickPointStorage.load(this).toMutableList()
            if (editIndex >= 0 && editIndex < points.size) {
                points[editIndex] = points[editIndex].copy(x = currentX, y = currentY)
            } else {
                points.add(ClickPoint(x = currentX, y = currentY, label = "点位 " + (points.size + 1)))
            }
            ClickPointStorage.save(this, points)
            val json = ClickPointStorage.toJson(points)
            AutoClickAccessibilityService.instance?.updateClickPoints(json)
            startService(Intent(this, FloatingWindowService::class.java).apply {
                action = "UPDATE_POINTS"; putExtra("points", json)
            })
            finish()
        } else {
            val intent = Intent().apply {
                putExtra("x", currentX); putExtra("y", currentY); putExtra("edit_index", editIndex)
            }
            setResult(RESULT_OK, intent); finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (standalone) {
            startService(Intent(this, FloatingWindowService::class.java).apply { action = "SHOW" })
        }
        setResult(RESULT_CANCELED); finish()
    }
}

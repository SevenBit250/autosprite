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
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class PickPositionActivity : AppCompatActivity() {

    private var currentX = 0f
    private var currentY = 0f
    private var hasPosition = false
    private var editIndex = -1
    private val existingPoints = mutableListOf<ClickPoint>()

    private lateinit var marker: View
    private lateinit var coordText: TextView
    private lateinit var labelBubble: TextView
    private lateinit var markerContainer: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editIndex = intent.getIntExtra("edit_index", -1)

        val json = intent.getStringExtra("points_json") ?: "[]"
        try { existingPoints.addAll(Gson().fromJson(json, object : TypeToken<List<ClickPoint>>() {}.type)) } catch (_: Exception) {}

        window.setStatusBarColor(0x88000000.toInt())
        window.setNavigationBarColor(0x88000000.toInt())

        val root = FrameLayout(this).apply { setBackgroundColor(0xCC000000.toInt()) }

        // Hint text
        val hintLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        val hintIcon = ImageView(this).apply { setImageResource(android.R.drawable.ic_menu_mylocation); setPadding(0, 0, 0, 24) }
        val hintTitle = TextView(this).apply { text = "\u89e6\u6478\u5c4f\u5e55\u9009\u62e9\u70b9\u51fb\u4f4d\u7f6e"; setTextColor(0xBBFFFFFF.toInt()); textSize = 16f }
        val hintSub = TextView(this).apply { text = "\u6309\u4f4f\u62d6\u52a8\u53ef\u8c03\u6574\u4f4d\u7f6e"; setTextColor(0x88FFFFFF.toInt()); textSize = 13f; setPadding(0, 8, 0, 0) }
        hintLayout.addView(hintIcon); hintLayout.addView(hintTitle); hintLayout.addView(hintSub)
        hintLayout.id = View.generateViewId()
        root.addView(hintLayout)

        // Marker container for existing points + current
        markerContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        root.addView(markerContainer)

        // Current position marker
        val markerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE; id = View.generateViewId()
        }
        labelBubble = TextView(this).apply {
            text = if (editIndex >= 0) existingPoints[editIndex].label else "\u65b0\u70b9\u4f4d"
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
            text = if (editIndex >= 0) "\u8c03\u6574\u70b9\u51fb\u4f4d\u7f6e" else "\u9009\u62e9\u70b9\u51fb\u4f4d\u7f6e"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 18f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(android.widget.Button(this).apply {
            text = "\u53d6\u6d88"; setTextColor(0xFFAAAAAA.toInt()); setBackgroundColor(0x00000000)
            setOnClickListener { setResult(RESULT_CANCELED); finish() }
        })
        topBar.addView(android.widget.Button(this).apply {
            text = "\u786e\u8ba4"; setTextColor(0xFF4CAF50.toInt()); setBackgroundColor(0x00000000)
            setOnClickListener { confirmPosition() }
        })
        root.addView(topBar)

        // Bottom hint
        val bottomHint = TextView(this).apply {
            text = "\u62d6\u52a8\u8c03\u6574\u4f4d\u7f6e \u00b7 \u70b9\u51fb\u53f3\u4e0a\u89d2 \u2713 \u786e\u8ba4"
            setTextColor(0x77FFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
            setPadding(16, 8, 16, 32)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            visibility = View.GONE; id = View.generateViewId()
        }
        root.addView(bottomHint)

        // Touch handling
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    showPosition(event.rawX, event.rawY)
                    findViewById<View>(hintLayout.id)?.visibility = View.GONE
                    findViewById<View>(bottomHint.id)?.visibility = View.VISIBLE
                    true
                }
                MotionEvent.ACTION_MOVE -> { showPosition(event.rawX, event.rawY); true }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }

        // If editing, show initial position
        if (editIndex >= 0) {
            currentX = intent.getFloatExtra("x", 0f)
            currentY = intent.getFloatExtra("y", 0f)
            hasPosition = true
            hintLayout.visibility = View.GONE
            bottomHint.visibility = View.VISIBLE
            showPosition(currentX, currentY)
        }

        setContentView(root)
    }

    private fun showPosition(x: Float, y: Float) {
        currentX = x; currentY = y; hasPosition = true
        marker.visibility = View.VISIBLE
        coordText.text = "(" + x.toInt() + ", " + y.toInt() + ")"
        val params = marker.layoutParams as FrameLayout.LayoutParams
        params.gravity = Gravity.TOP or Gravity.START
        params.leftMargin = (x - marker.width / 2f).toInt().coerceAtLeast(0)
        params.topMargin = (y - marker.height).toInt().coerceAtLeast(0)
        marker.layoutParams = params
    }

    private fun confirmPosition() {
        if (!hasPosition) return
        val intent = Intent().apply {
            putExtra("x", currentX); putExtra("y", currentY); putExtra("edit_index", editIndex)
        }
        setResult(RESULT_OK, intent); finish()
    }

    override fun onBackPressed() { setResult(RESULT_CANCELED); finish() }
}
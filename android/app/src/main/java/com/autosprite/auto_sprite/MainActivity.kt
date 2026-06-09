package com.autosprite.auto_sprite

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.autosprite.auto_sprite.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val points = mutableListOf<ClickPoint>()
    private var isFloating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = PointAdapter()

        binding.fab.setOnClickListener { openPickPosition(-1) }
        binding.btnToggleFloating.setOnClickListener { toggleFloating() }

        updateUI()
    }

    override fun onResume() {
        super.onResume()
        updateUI()
    }

    private fun updateUI() {
        val accGranted = isAccessibilityEnabled()
        val overlayGranted = isOverlayEnabled()

        binding.cardAccessibility.visibility = if (accGranted) View.GONE else View.VISIBLE
        binding.cardOverlay.visibility = if (overlayGranted) View.GONE else View.VISIBLE

        binding.cardAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.cardOverlay.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
        }

        points.clear()
        points.addAll(ClickPointStorage.load(this))
        binding.recyclerView.adapter?.notifyDataSetChanged()
        binding.emptyView.visibility = if (points.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerView.visibility = if (points.isEmpty()) View.GONE else View.VISIBLE
        updateFloatingButton()
    }

    private fun updateFloatingButton() {
        if (isFloating) {
            binding.btnToggleFloating.setImageResource(R.drawable.ic_visibility_off)
            binding.btnToggleFloating.imageTintList = android.content.res.ColorStateList.valueOf(0xFFF44336.toInt())
        } else {
            binding.btnToggleFloating.setImageResource(R.drawable.ic_visibility)
            binding.btnToggleFloating.imageTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        // Method 1: Check running instance (most reliable)
        if (AutoClickAccessibilityService.instance != null) return true
        // Method 2: Check Settings.Secure for enabled accessibility services
        try {
            val enabledServices = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val serviceName = "$packageName/com.autosprite.auto_sprite.AutoClickAccessibilityService"
            return enabledServices.contains(serviceName)
        } catch (_: Exception) { return false }
    }

    private fun isOverlayEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(this) else true
    }

    private fun openPickPosition(editIndex: Int) {
        val intent = Intent(this, PickPositionActivity::class.java)
        intent.putExtra("edit_index", editIndex)
        if (editIndex >= 0) {
            intent.putExtra("x", points[editIndex].x)
            intent.putExtra("y", points[editIndex].y)
        }
        intent.putExtra("points_json", ClickPointStorage.toJson(points))
        pickPositionLauncher.launch(intent)
    }

    private val pickPositionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val x = data.getFloatExtra("x", 0f)
            val y = data.getFloatExtra("y", 0f)
            val editIndex = data.getIntExtra("edit_index", -1)
            if (editIndex >= 0 && editIndex < points.size) {
                points[editIndex] = points[editIndex].copy(x = x, y = y)
            } else {
                points.add(ClickPoint(x = x, y = y, label = "\u70b9\u4f4d " + (points.size + 1)))
            }
            saveAndSync()
            updateUI()
        }
    }

    private fun toggleFloating() {
        if (isFloating) {
            AutoClickAccessibilityService.instance?.stopAllClicking()
            startService(Intent(this, FloatingWindowService::class.java).apply { action = "HIDE" })
            isFloating = false
        } else {
            if (!isAccessibilityEnabled() || !isOverlayEnabled()) {
                AlertDialog.Builder(this)
                    .setMessage("\u8bf7\u5148\u6388\u4e88\u6240\u6709\u6743\u9650")
                    .setPositiveButton("\u597d", null).show()
                return
            }
            // Reload points for current screen orientation
            points.clear(); points.addAll(ClickPointStorage.load(this))
            val json = ClickPointStorage.toJson(points)
            AutoClickAccessibilityService.instance?.updateClickPoints(json)
            startService(Intent(this, FloatingWindowService::class.java).apply { action = "SHOW" })
            startService(Intent(this, FloatingWindowService::class.java).apply {
                action = "UPDATE_POINTS"; putExtra("points", json)
            })
            isFloating = true
        }
        updateFloatingButton()
    }

    private fun saveAndSync() {
        ClickPointStorage.save(this, points)
        val json = ClickPointStorage.toJson(points)
        AutoClickAccessibilityService.instance?.updateClickPoints(json)
        if (isFloating) {
            startService(Intent(this, FloatingWindowService::class.java).apply {
                action = "UPDATE_POINTS"; putExtra("points", json)
            })
        }
    }

    inner class PointAdapter : RecyclerView.Adapter<PointAdapter.ViewHolder>() {
        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val label: TextView = view.findViewById(R.id.tv_label)
            val coord: TextView = view.findViewById(R.id.tv_coord)
            val interval: EditText = view.findViewById(R.id.et_interval)
            val pressDuration: EditText = view.findViewById(R.id.et_press_duration)
            val toggle: Switch = view.findViewById(R.id.switch_enabled)
            val btnEdit: ImageButton = view.findViewById(R.id.btn_edit)
            val btnDelete: ImageButton = view.findViewById(R.id.btn_delete)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            return ViewHolder(LayoutInflater.from(this@MainActivity).inflate(R.layout.item_click_point, parent, false))
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val point = points[position]
            holder.label.text = point.label.ifEmpty { "\u70b9\u4f4d " + (position + 1) }
            holder.coord.text = "(" + point.x.toInt() + ", " + point.y.toInt() + ")"
            holder.interval.setText(point.intervalMs.toString())
            holder.pressDuration.setText(point.pressDurationMs.toString())
            holder.toggle.setOnCheckedChangeListener(null)
            holder.toggle.isChecked = point.enabled
            holder.itemView.background.setTint(
                if (point.enabled) 0x1A4CAF50.toInt() else 0x1A666666.toInt()
            )

            holder.label.setOnClickListener {
                val input = EditText(this@MainActivity).apply { setText(point.label); setSingleLine() }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("\u4fee\u6539\u540d\u79f0").setView(input)
                    .setPositiveButton("\u786e\u5b9a") { _, _ ->
                        points[position] = point.copy(label = input.text.toString())
                        saveAndSync(); notifyItemChanged(position)
                    }.setNegativeButton("\u53d6\u6d88", null).show()
            }

            holder.interval.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    val ms = holder.interval.text.toString().toLongOrNull()?.coerceIn(50, 60000) ?: 500
                    points[position] = point.copy(intervalMs = ms)
                    saveAndSync(); true
                } else false
            }

            holder.pressDuration.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    val ms = holder.pressDuration.text.toString().toLongOrNull()?.coerceIn(10, 5000) ?: 100
                    points[position] = point.copy(pressDurationMs = ms)
                    saveAndSync(); true
                } else false
            }

            holder.toggle.setOnCheckedChangeListener { _, isChecked ->
                points[position] = point.copy(enabled = isChecked)
                AutoClickAccessibilityService.instance?.togglePoint(point.id, isChecked)
                saveAndSync(); notifyItemChanged(position)
            }

            holder.btnEdit.setOnClickListener { openPickPosition(holder.adapterPosition) }
            holder.btnDelete.setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("\u5220\u9664\u70b9\u4f4d")
                    .setMessage("\u786e\u5b9a\u5220\u9664\u8be5\u70b9\u4f4d\uff1f")
                    .setPositiveButton("\u5220\u9664") { _, _ ->
                        val pos = holder.adapterPosition
                        if (pos in points.indices) { points.removeAt(pos); saveAndSync(); updateUI() }
                    }.setNegativeButton("\u53d6\u6d88", null).show()
            }
        }
        override fun getItemCount() = points.size
    }
}
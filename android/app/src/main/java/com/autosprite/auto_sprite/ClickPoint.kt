package com.autosprite.auto_sprite

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

data class ClickPoint(
    val id: String = UUID.randomUUID().toString(),
    var x: Float = 0f,
    var y: Float = 0f,
    var intervalMs: Long = 500,
    var pressDurationMs: Long = 100,
    var enabled: Boolean = true,
    var label: String = ""
)

object ClickPointStorage {
    private const val KEY_POINTS = "click_points"
    private const val KEY_VERSION = "click_points_version"
    private const val CURRENT_VERSION = 1
    private val gson = Gson()
    private val type = object : TypeToken<List<ClickPoint>>() {}.type

    /** Get current screen size in pixels. Uses displayMetrics for consistency across contexts. */
    fun getScreenSize(context: Context): Pair<Int, Int> {
        val dm = context.resources.displayMetrics
        return Pair(dm.widthPixels, dm.heightPixels)
    }

    /** Load points, denormalized to current screen dimensions. */
    fun load(context: Context): List<ClickPoint> {
        val prefs = context.getSharedPreferences("auto_sprite", Context.MODE_PRIVATE)
        val version = prefs.getInt(KEY_VERSION, 0)
        val json = prefs.getString(KEY_POINTS, null) ?: return emptyList()
        val points: List<ClickPoint> = try {
            gson.fromJson(json, type)
        } catch (_: Exception) {
            emptyList()
        }

        if (points.isEmpty()) return emptyList()

        if (version < CURRENT_VERSION) {
            // Old format: raw pixel values. Normalize and re-save.
            val (sw, sh) = getScreenSize(context)
            val normalized = points.map { p ->
                p.copy(x = p.x / sw, y = p.y / sh)
            }
            saveNormalized(context, normalized)
            return denormalize(normalized, context)
        }

        // Current format: normalized (0..1). Denormalize for current screen.
        return denormalize(points, context)
    }

    /** Save points. Coordinates are normalized to 0..1 before storing. */
    fun save(context: Context, points: List<ClickPoint>) {
        val normalized = normalize(points, context)
        saveNormalized(context, normalized)
    }

    /** Serialize to JSON with current raw-pixel coordinates (for IPC). */
    fun toJson(points: List<ClickPoint>): String = gson.toJson(points)

    // ── private ──

    private fun normalize(points: List<ClickPoint>, context: Context): List<ClickPoint> {
        val (sw, sh) = getScreenSize(context)
        return points.map { p -> p.copy(x = p.x / sw, y = p.y / sh) }
    }

    private fun denormalize(points: List<ClickPoint>, context: Context): List<ClickPoint> {
        val (sw, sh) = getScreenSize(context)
        return points.map { p -> p.copy(x = p.x * sw, y = p.y * sh) }
    }

    private fun saveNormalized(context: Context, points: List<ClickPoint>) {
        val prefs = context.getSharedPreferences("auto_sprite", Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_VERSION, CURRENT_VERSION)
            .putString(KEY_POINTS, gson.toJson(points))
            .apply()
    }
}

package com.autosprite.auto_sprite

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

data class ClickPoint(
    val id: String = UUID.randomUUID().toString(),
    var x: Float = 0f,
    var y: Float = 0f,
    var intervalMs: Long = 500,
    var enabled: Boolean = true,
    var label: String = ""
)

object ClickPointStorage {
    private const val KEY_POINTS = "click_points"
    private val gson = Gson()
    private val type = object : TypeToken<List<ClickPoint>>() {}.type

    fun load(context: android.content.Context): List<ClickPoint> {
        val prefs = context.getSharedPreferences("auto_sprite", android.content.Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_POINTS, null) ?: return emptyList()
        return try { gson.fromJson(json, type) } catch (_: Exception) { emptyList() }
    }

    fun save(context: android.content.Context, points: List<ClickPoint>) {
        val prefs = context.getSharedPreferences("auto_sprite", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_POINTS, gson.toJson(points)).apply()
    }

    fun toJson(points: List<ClickPoint>): String = gson.toJson(points)
}

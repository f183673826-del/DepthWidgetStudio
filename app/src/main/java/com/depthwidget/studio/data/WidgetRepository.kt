package com.depthwidget.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class WidgetRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("depth_widget_v2", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun saveConfig(widgetId: Int, config: WidgetConfig) {
        val updated = config.copy(widgetId = widgetId)
        val encoded = json.encodeToString(updated)
        prefs.edit()
            .putString("widget_$widgetId", encoded)
            .putString("last_config", encoded)
            .apply()
    }

    fun loadConfig(widgetId: Int): WidgetConfig {
        val raw = prefs.getString("widget_$widgetId", null)
            ?: prefs.getString("last_config", null)
            ?: return WidgetConfig(widgetId = widgetId)
        return runCatching {
            json.decodeFromString<WidgetConfig>(raw).copy(widgetId = widgetId)
        }.getOrElse { WidgetConfig(widgetId = widgetId) }
    }

    fun saveCustomPreset(config: WidgetConfig) {
        val encoded = json.encodeToString(config)
        prefs.edit().putString("user_custom_preset", encoded).apply()
    }

    fun loadCustomPreset(): WidgetConfig? {
        val raw = prefs.getString("user_custom_preset", null) ?: return null
        return runCatching { json.decodeFromString<WidgetConfig>(raw) }.getOrNull()
    }

    fun deleteConfig(widgetId: Int) {
        prefs.edit().remove("widget_$widgetId").apply()
    }

    fun saveBitmap(fileName: String, bitmap: Bitmap): String {
        val dir = File(context.filesDir, "media_cache").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return file.absolutePath
    }

    fun loadBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    fun importFont(uri: Uri, displayName: String): String? {
        return runCatching {
            val dir = File(context.filesDir, "fonts").apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val target = File(dir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                }
            }
            if (target.exists() && target.length() > 0) target.absolutePath else null
        }.getOrNull()
    }
}

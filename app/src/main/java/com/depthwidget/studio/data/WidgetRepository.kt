package com.depthwidget.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

class WidgetRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("depth_widget_configs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun saveConfig(widgetId: Int, config: WidgetConfig) {
        val updated = config.copy(widgetId = widgetId)
        prefs.edit().putString("widget_$widgetId", json.encodeToString(updated)).apply()
        // Также сохраняем как дефолтный шаблон для новых виджетов
        prefs.edit().putString("default_config", json.encodeToString(updated)).apply()
    }

    fun loadConfig(widgetId: Int): WidgetConfig {
        val raw = prefs.getString("widget_$widgetId", null)
            ?: prefs.getString("default_config", null)
            ?: return WidgetConfig(widgetId = widgetId)
        return runCatching { json.decodeFromString<WidgetConfig>(raw).copy(widgetId = widgetId) }
            .getOrElse { WidgetConfig(widgetId = widgetId) }
    }

    fun deleteConfig(widgetId: Int) {
        prefs.edit().remove("widget_$widgetId").apply()
        getWidgetDir(widgetId).deleteRecursively()
    }

    fun getAllWidgetIds(): List<Int> {
        return prefs.all.keys
            .filter { it.startsWith("widget_") }
            .mapNotNull { it.removePrefix("widget_").toIntOrNull() }
    }

    fun saveBitmap(widgetId: Int, fileName: String, bitmap: Bitmap): String {
        val dir = getWidgetDir(widgetId)
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return file.absolutePath
    }

    fun saveAnimationFrames(widgetId: Int, frames: List<Bitmap>): List<String> {
        val dir = File(getWidgetDir(widgetId), "frames").apply {
            deleteRecursively()
            mkdirs()
        }
        return frames.mapIndexed { index, bmp ->
            val file = File(dir, "frame_$index.png")
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            file.absolutePath
        }
    }

    fun loadBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        return if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    }

    private fun getWidgetDir(widgetId: Int): File {
        return File(context.filesDir, "widgets/w_$widgetId").apply { mkdirs() }
    }
}

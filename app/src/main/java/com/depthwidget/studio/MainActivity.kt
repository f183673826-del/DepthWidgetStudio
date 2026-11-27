package com.depthwidget.studio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetRepository
import com.depthwidget.studio.ui.editor.WidgetEditorScreen
import com.depthwidget.studio.ui.theme.DepthWidgetTheme
import com.depthwidget.studio.widget.DepthWidgetProvider
import com.depthwidget.studio.widget.DepthWidgetSmallProvider

class MainActivity : ComponentActivity() {

    private var launchedForWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        launchedForWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val repo = WidgetRepository(this)
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val mediumProvider = ComponentName(this, DepthWidgetProvider::class.java)
        val smallProvider = ComponentName(this, DepthWidgetSmallProvider::class.java)

        val allExistingIds = (
            appWidgetManager.getAppWidgetIds(mediumProvider).toList() +
            appWidgetManager.getAppWidgetIds(smallProvider).toList()
        ).distinct()

        val initialSelectedId = when {
            launchedForWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID -> launchedForWidgetId
            allExistingIds.isNotEmpty() -> allExistingIds.first()
            else -> AppWidgetManager.INVALID_APPWIDGET_ID
        }

        setContent {
            DepthWidgetTheme {
                var selectedId by remember { mutableIntStateOf(initialSelectedId) }
                val currentConfig = remember(selectedId) {
                    if (selectedId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                        repo.loadConfig(selectedId)
                    } else {
                        repo.loadConfig(0)
                    }
                }

                WidgetEditorScreen(
                    selectedWidgetId = selectedId,
                    existingWidgetIds = allExistingIds,
                    onSelectWidgetId = { selectedId = it },
                    initialConfig = currentConfig,
                    repo = repo,
                    onDone = { savedConfig ->
                        applyWidget(repo, selectedId, savedConfig)
                    }
                )
            }
        }
    }

    private fun applyWidget(repo: WidgetRepository, targetWidgetId: Int, config: WidgetConfig) {
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val mediumProvider = ComponentName(this, DepthWidgetProvider::class.java)
        val smallProvider = ComponentName(this, DepthWidgetSmallProvider::class.java)

        if (targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            repo.saveConfig(targetWidgetId, config)
            DepthWidgetProvider.updateWidget(this, appWidgetManager, targetWidgetId)
            if (launchedForWidgetId == targetWidgetId) {
                val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, targetWidgetId)
                setResult(RESULT_OK, result)
            } else {
                Toast.makeText(this, "Виджет #$targetWidgetId обновлён!", Toast.LENGTH_SHORT).show()
            }
            finish()
            return
        }

        // Режим «+ Новый»: сохраняем шаблон и предлагаем закрепить новый виджет
        repo.saveConfig(0, config)
        if (appWidgetManager.isRequestPinAppWidgetSupported) {
            val targetProvider = if (config.gridCols == 1 && config.gridRows == 1) smallProvider else mediumProvider
            appWidgetManager.requestPinAppWidget(targetProvider, null, null)
        } else {
            Toast.makeText(
                this,
                "Готово! Добавьте «Depth Фото» через меню виджетов на рабочем столе",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

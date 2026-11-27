package com.depthwidget.studio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetRepository
import com.depthwidget.studio.ui.editor.WidgetEditorScreen
import com.depthwidget.studio.ui.theme.DepthWidgetTheme
import com.depthwidget.studio.widget.DepthWidgetProvider
import com.depthwidget.studio.widget.DepthWidgetSmallProvider

class MainActivity : ComponentActivity() {

    private var configuringWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        configuringWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val repo = WidgetRepository(this)
        val initialConfig = if (configuringWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            repo.loadConfig(configuringWidgetId)
        } else {
            repo.loadConfig(0)
        }

        setContent {
            DepthWidgetTheme {
                WidgetEditorScreen(
                    initialConfig = initialConfig,
                    repo = repo,
                    onDone = { savedConfig ->
                        applyWidget(repo, savedConfig)
                    }
                )
            }
        }
    }

    private fun applyWidget(repo: WidgetRepository, config: WidgetConfig) {
        val appWidgetManager = AppWidgetManager.getInstance(this)

        if (configuringWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            repo.saveConfig(configuringWidgetId, config)
            DepthWidgetProvider.updateWidget(this, appWidgetManager, configuringWidgetId)
            val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configuringWidgetId)
            setResult(RESULT_OK, result)
            finish()
            return
        }

        repo.saveConfig(0, config)

        val mediumProvider = ComponentName(this, DepthWidgetProvider::class.java)
        val smallProvider = ComponentName(this, DepthWidgetSmallProvider::class.java)

        val allIds = (
            appWidgetManager.getAppWidgetIds(mediumProvider).toList() +
            appWidgetManager.getAppWidgetIds(smallProvider).toList()
        )

        if (allIds.isNotEmpty()) {
            allIds.forEach { id ->
                repo.saveConfig(id, config.copy(widgetId = id))
                DepthWidgetProvider.updateWidget(this, appWidgetManager, id)
            }
            Toast.makeText(this, "Виджет обновлён!", Toast.LENGTH_SHORT).show()
            finish()
        } else if (appWidgetManager.isRequestPinAppWidgetSupported) {
            val targetProvider = if (config.gridCols == 1 && config.gridRows == 1) {
                smallProvider
            } else {
                mediumProvider
            }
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

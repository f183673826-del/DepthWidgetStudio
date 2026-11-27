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
import com.depthwidget.studio.ui.editor.EditorMediaPayload
import com.depthwidget.studio.ui.editor.WidgetEditorScreen
import com.depthwidget.studio.ui.theme.DepthWidgetTheme
import com.depthwidget.studio.widget.DepthWidgetProvider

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
                    onApplyWidget = { config, payload ->
                        saveAndPushWidget(repo, config, payload)
                    }
                )
            }
        }
    }

    private fun saveAndPushWidget(
        repo: WidgetRepository,
        config: WidgetConfig,
        payload: EditorMediaPayload
    ) {
        val targetId = if (configuringWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            configuringWidgetId
        } else {
            0
        }

        val dayPath = payload.dayBitmap?.let { repo.saveBitmap(targetId, "day_bg.png", it) } ?: config.dayImagePath
        val nightPath = payload.nightBitmap?.let { repo.saveBitmap(targetId, "night_bg.png", it) } ?: config.nightImagePath
        val fgPath = payload.foregroundCutout?.let { repo.saveBitmap(targetId, "fg_cutout.png", it) } ?: config.foregroundCutoutPath
        val framePaths = if (payload.animationFrames.size > 1) {
            repo.saveAnimationFrames(targetId, payload.animationFrames)
        } else {
            config.animationFramePaths
        }
        val galleryPaths = if (payload.galleryBitmaps.isNotEmpty()) {
            payload.galleryBitmaps.mapIndexed { idx, bmp ->
                repo.saveBitmap(targetId, "gallery_$idx.png", bmp)
            }
        } else {
            config.galleryImagePaths
        }

        val finalConfig = config.copy(
            widgetId = targetId,
            dayImagePath = dayPath,
            nightImagePath = nightPath,
            foregroundCutoutPath = fgPath,
            animationFramePaths = framePaths,
            galleryImagePaths = galleryPaths
        )
        repo.saveConfig(targetId, finalConfig)

        val appWidgetManager = AppWidgetManager.getInstance(this)

        if (configuringWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            DepthWidgetProvider.updateWidget(this, appWidgetManager, configuringWidgetId)
            DepthWidgetProvider.syncLiveService(this)
            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configuringWidgetId)
            setResult(RESULT_OK, resultValue)
            finish()
        } else {
            // Обновляем все существующие виджеты или предлагаем закрепить новый на рабочем столе
            val provider = ComponentName(this, DepthWidgetProvider::class.java)
            val existingIds = appWidgetManager.getAppWidgetIds(provider)
            if (existingIds.isNotEmpty()) {
                existingIds.forEach { id ->
                    repo.saveConfig(id, finalConfig.copy(widgetId = id))
                    DepthWidgetProvider.updateWidget(this, appWidgetManager, id)
                }
                DepthWidgetProvider.syncLiveService(this)
                Toast.makeText(this, "Виджет обновлён на рабочем столе!", Toast.LENGTH_SHORT).show()
            } else if (appWidgetManager.isRequestPinAppWidgetSupported) {
                appWidgetManager.requestPinAppWidget(provider, null, null)
            } else {
                Toast.makeText(this, "Добавьте виджет «Depth 3D Widget» через рабочий стол", Toast.LENGTH_LONG).show()
            }
        }
    }
}

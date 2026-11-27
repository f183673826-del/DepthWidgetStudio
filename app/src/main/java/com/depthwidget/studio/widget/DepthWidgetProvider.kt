package com.depthwidget.studio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import com.depthwidget.studio.R
import com.depthwidget.studio.data.TapActionType
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetRepository
import com.depthwidget.studio.render.WidgetLayerRenderer

class DepthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
        syncLiveService(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val repo = WidgetRepository(context)
        appWidgetIds.forEach { repo.deleteConfig(it) }
        syncLiveService(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == ACTION_TAP_LEFT || action == ACTION_TAP_RIGHT) {
            val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val repo = WidgetRepository(context)
            val config = repo.loadConfig(widgetId)
            val tapType = if (action == ACTION_TAP_LEFT) config.leftTapAction else config.rightTapAction
            handleTapAction(context, widgetId, config, tapType, repo)
        }
    }

    private fun handleTapAction(
        context: Context,
        widgetId: Int,
        config: WidgetConfig,
        actionType: TapActionType,
        repo: WidgetRepository
    ) {
        when (actionType) {
            TapActionType.NONE -> Unit
            TapActionType.OPEN_APP -> {
                val launch = context.packageManager.getLaunchIntentForPackage(config.targetPackageName)
                launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) context.startActivity(launch)
            }
            TapActionType.NEXT_IMAGE -> {
                if (config.galleryImagePaths.isNotEmpty()) {
                    val nextIdx = (config.currentGalleryIndex + 1) % config.galleryImagePaths.size
                    val updated = config.copy(
                        currentGalleryIndex = nextIdx,
                        dayImagePath = config.galleryImagePaths[nextIdx]
                    )
                    repo.saveConfig(widgetId, updated)
                    updateWidget(context, AppWidgetManager.getInstance(context), widgetId)
                }
            }
            TapActionType.TOGGLE_MUSIC -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
        }
    }

    companion object {
        const val ACTION_TAP_LEFT = "com.depthwidget.studio.ACTION_TAP_LEFT"
        const val ACTION_TAP_RIGHT = "com.depthwidget.studio.ACTION_TAP_RIGHT"
        private const val RENDER_SIZE = 480

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val repo = WidgetRepository(context)
            val config = repo.loadConfig(appWidgetId)
            val views = RemoteViews(context.packageName, R.layout.widget_depth)

            val isNight = (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

            // Слой 1: Анимация (GIF / MP4) или статичный фон (День / Ночь)
            if (config.animationFramePaths.size > 1) {
                views.setViewVisibility(R.id.widget_bg_image, View.GONE)
                views.setViewVisibility(R.id.widget_bg_flipper, View.VISIBLE)
                views.removeAllViews(R.id.widget_bg_flipper)
                config.animationFramePaths.take(10).forEach { framePath ->
                    val frameBmp = repo.loadBitmap(framePath)
                    if (frameBmp != null) {
                        val renderedFrame = WidgetLayerRenderer.renderBackgroundLayer(
                            frameBmp, RENDER_SIZE, RENDER_SIZE, config
                        )
                        val frameView = RemoteViews(context.packageName, R.layout.widget_flipper_frame)
                        frameView.setImageViewBitmap(R.id.flipper_frame_image, renderedFrame)
                        views.addView(R.id.widget_bg_flipper, frameView)
                    }
                }
            } else {
                views.setViewVisibility(R.id.widget_bg_flipper, View.GONE)
                views.setViewVisibility(R.id.widget_bg_image, View.VISIBLE)
                val bgPath = if (config.autoDayNightSwitch && isNight && !config.nightImagePath.isNullOrBlank()) {
                    config.nightImagePath
                } else {
                    config.dayImagePath
                }
                val bgSource = repo.loadBitmap(bgPath)
                val bgRendered = WidgetLayerRenderer.renderBackgroundLayer(
                    bgSource, RENDER_SIZE, RENDER_SIZE, config
                )
                views.setImageViewBitmap(R.id.widget_bg_image, bgRendered)
            }

            // Слой 2: Текст или системные часы (за объектом)
            val topPadPx = (config.textTopOffsetDp * context.resources.displayMetrics.density).toInt()
            if (config.useClockInsteadOfText) {
                views.setViewVisibility(R.id.widget_title_text, View.GONE)
                views.setViewVisibility(R.id.widget_clock_text, View.VISIBLE)
                views.setTextColor(R.id.widget_clock_text, config.textColorHex.toInt())
                views.setTextViewTextSize(R.id.widget_clock_text, TypedValue.COMPLEX_UNIT_SP, config.textSizeSp)
                views.setViewPadding(R.id.widget_clock_text, 0, topPadPx, 0, 0)
            } else {
                views.setViewVisibility(R.id.widget_clock_text, View.GONE)
                views.setViewVisibility(R.id.widget_title_text, View.VISIBLE)
                views.setTextViewText(R.id.widget_title_text, config.titleText)
                views.setTextColor(R.id.widget_title_text, config.textColorHex.toInt())
                views.setTextViewTextSize(R.id.widget_title_text, TypedValue.COMPLEX_UNIT_SP, config.textSizeSp)
                views.setViewPadding(R.id.widget_title_text, 0, topPadPx, 0, 0)
            }

            // Слой 3: Вырезанный персонаж (Depth Effect + стикер-обводка)
            val fgSource = if (config.depthEffectEnabled) repo.loadBitmap(config.foregroundCutoutPath) else null
            if (fgSource != null) {
                views.setViewVisibility(R.id.widget_fg_cutout, View.VISIBLE)
                val fgRendered = WidgetLayerRenderer.renderForegroundLayer(
                    fgSource, RENDER_SIZE, RENDER_SIZE, config
                )
                views.setImageViewBitmap(R.id.widget_fg_cutout, fgRendered)
            } else {
                views.setViewVisibility(R.id.widget_fg_cutout, View.GONE)
            }

            // Слой 4: Неоновая рамка
            val borderBmp = WidgetLayerRenderer.renderBorderWithNeon(RENDER_SIZE, RENDER_SIZE, config, 1f)
            views.setImageViewBitmap(R.id.widget_border_overlay, borderBmp)

            // Слой 5: Зоны нажатия
            views.setOnClickPendingIntent(R.id.zone_left, buildZoneIntent(context, ACTION_TAP_LEFT, appWidgetId, 1))
            views.setOnClickPendingIntent(R.id.zone_right, buildZoneIntent(context, ACTION_TAP_RIGHT, appWidgetId, 2))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildZoneIntent(
            context: Context,
            action: String,
            widgetId: Int,
            reqOffset: Int
        ): PendingIntent {
            val intent = Intent(context, DepthWidgetProvider::class.java).apply {
                this.action = action
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                widgetId * 10 + reqOffset,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun syncLiveService(context: Context) {
            val repo = WidgetRepository(context)
            val needsLive = repo.getAllWidgetIds().any { id ->
                val cfg = repo.loadConfig(id)
                cfg.parallaxEnabled || cfg.musicPulseEnabled
            }
            val serviceIntent = Intent(context, LiveEffectsService::class.java)
            if (needsLive) {
                runCatching { context.startForegroundService(serviceIntent) }
            } else {
                context.stopService(serviceIntent)
            }
        }
    }
}

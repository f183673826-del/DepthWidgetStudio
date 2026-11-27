package com.depthwidget.studio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import com.depthwidget.studio.MainActivity
import com.depthwidget.studio.R
import com.depthwidget.studio.data.*
import com.depthwidget.studio.render.WidgetCompositeRenderer
import kotlin.math.min

open class DepthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId, animateTransition = false)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, overrideOptions = newOptions, animateTransition = false)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val repo = WidgetRepository(context)
        appWidgetIds.forEach { repo.deleteConfig(it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_TAP) {
            val widgetId = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
            )
            if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

            val repo = WidgetRepository(context)
            val config = repo.loadConfig(widgetId)

            when (config.tapMode) {
                WidgetTapMode.NONE -> Unit
                WidgetTapMode.OPEN_EDITOR -> openEditor(context, widgetId)
                WidgetTapMode.LAUNCH_APP -> {
                    val pkgName = config.launchPackageName
                    val launchIntent = pkgName?.let { context.packageManager.getLaunchIntentForPackage(it) }
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                    } else {
                        openEditor(context, widgetId)
                    }
                }
                WidgetTapMode.NEXT_PHOTO_OR_EDIT -> {
                    if (config.photos.size > 1) {
                        val nextIndex = (config.activePhotoIndex + 1) % config.photos.size
                        val nextSlot = 1 - (config.flipperSlot % 2)
                        val updated = config.copy(activePhotoIndex = nextIndex, flipperSlot = nextSlot)
                        repo.saveConfig(widgetId, updated)
                        updateWidget(
                            context,
                            AppWidgetManager.getInstance(context),
                            widgetId,
                            animateTransition = updated.transitionAnim != TransitionAnim.NONE
                        )
                    } else {
                        openEditor(context, widgetId)
                    }
                }
            }
        }
    }

    private fun openEditor(context: Context, widgetId: Int) {
        val editIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        context.startActivity(editIntent)
    }

    companion object {
        const val ACTION_WIDGET_TAP = "com.depthwidget.studio.ACTION_WIDGET_TAP"

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            overrideOptions: Bundle? = null,
            animateTransition: Boolean = false
        ) {
            val repo = WidgetRepository(context)
            val config = repo.loadConfig(appWidgetId)
            val options = overrideOptions ?: appWidgetManager.getAppWidgetOptions(appWidgetId)

            val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val widthDp = if (isLandscape) {
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            } else {
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            }
            val heightDp = if (isLandscape) {
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            } else {
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            }

            val actualWdp = if (widthDp > 20) widthDp.toFloat() else (config.gridCols * 76f)
            val actualHdp = if (heightDp > 20) heightDp.toFloat() else (config.gridRows * 76f)
            val aspectRatio = actualWdp / actualHdp

            val (renderW, renderH) = WidgetCompositeRenderer.computeSafeRenderSize(aspectRatio)
            val pxPerDp = renderW / actualWdp
            val cornerRadiusPx = (config.cornerStyle.radiusDp * pxPerDp).coerceAtMost(min(renderW, renderH) / 2f)

            val slot = config.activePhoto
            val bgBmp = repo.loadBitmap(slot?.imagePath)
            val fgBmp = if (config.depthEffectEnabled || config.liquidGlassBgEnabled) {
                repo.loadBitmap(slot?.cutoutPath)
            } else null

            val composite = WidgetCompositeRenderer.renderComposite(
                widthPx = renderW,
                heightPx = renderH,
                cornerRadiusPx = cornerRadiusPx,
                config = config,
                photoSlot = slot,
                bgBitmap = bgBmp,
                fgBitmap = fgBmp
            )

            val useFlipper = config.photos.size > 1 && config.transitionAnim != TransitionAnim.NONE
            val layoutRes = if (useFlipper) {
                when (config.transitionAnim) {
                    TransitionAnim.FADE -> R.layout.widget_depth_fade
                    TransitionAnim.SLIDE_HORIZONTAL -> R.layout.widget_depth_slide_h
                    TransitionAnim.SLIDE_VERTICAL -> R.layout.widget_depth_slide_v
                    TransitionAnim.NONE -> R.layout.widget_depth
                }
            } else {
                R.layout.widget_depth
            }

            val views = RemoteViews(context.packageName, layoutRes)

            if (useFlipper) {
                val targetImgId = if (config.flipperSlot % 2 == 0) R.id.widget_img_0 else R.id.widget_img_1
                views.setImageViewBitmap(targetImgId, composite)
                if (animateTransition) {
                    views.showNext(R.id.widget_flipper)
                } else {
                    views.setDisplayedChild(R.id.widget_flipper, config.flipperSlot % 2)
                }
            } else {
                views.setImageViewBitmap(R.id.widget_composite_image, composite)
            }

            val tapIntent = Intent(context, DepthWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_TAP
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val pendingTap = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingTap)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}

class DepthWidgetSmallProvider : DepthWidgetProvider()

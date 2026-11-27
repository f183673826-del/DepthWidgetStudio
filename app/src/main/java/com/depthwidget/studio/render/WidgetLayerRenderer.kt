package com.depthwidget.studio.render

import android.graphics.*
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetShape
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object WidgetLayerRenderer {

    /**
     * Обрезает изображение под выбранную форму виджета и при необходимости
     * накладывает эффект матового стекла (glassmorphism).
     */
    fun renderBackgroundLayer(
        source: Bitmap?,
        width: Int,
        height: Int,
        config: WidgetConfig
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = buildShapePath(width.toFloat(), height.toFloat(), config.shape, config.cornerRadiusDp * 2.5f)

        canvas.save()
        canvas.clipPath(path)

        if (source != null) {
            val scaled = centerCropBitmap(source, width, height)
            canvas.drawBitmap(scaled, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        } else {
            canvas.drawColor(Color.parseColor("#1A0B24"))
        }

        if (config.glassmorphismEnabled) {
            // Полупрозрачный слой матового стекла + верхний блик
            val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(
                        Color.argb(90, 255, 255, 255),
                        Color.argb(35, 255, 255, 255),
                        Color.argb(70, 200, 180, 255)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glassPaint)
        }

        canvas.restore()
        return out
    }

    /**
     * Рендерит вырезанного персонажа (слой 3).
     * Если включён режим стикера, добавляет чёткую белую/цветную обводку вокруг силуэта.
     */
    fun renderForegroundLayer(
        cutout: Bitmap,
        width: Int,
        height: Int,
        config: WidgetConfig
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = buildShapePath(width.toFloat(), height.toFloat(), config.shape, config.cornerRadiusDp * 2.5f)
        val cropped = centerCropBitmap(cutout, width, height)

        canvas.save()
        canvas.clipPath(path)

        if (config.stickerOutlineEnabled) {
            val alphaMask = cropped.extractAlpha()
            val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.stickerOutlineColorHex.toInt()
            }
            val radius = 10f
            val steps = 16
            for (i in 0 until steps) {
                val angle = (2.0 * Math.PI * i / steps)
                val dx = (cos(angle) * radius).toFloat()
                val dy = (sin(angle) * radius).toFloat()
                canvas.drawBitmap(alphaMask, dx, dy, outlinePaint)
            }
            alphaMask.recycle()
        }

        canvas.drawBitmap(cropped, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        canvas.restore()
        return out
    }

    /**
     * Создаёт рамку с неоновым свечением (и поддержкой пульсации pulseFactor под музыку).
     */
    fun renderBorderWithNeon(
        width: Int,
        height: Int,
        config: WidgetConfig,
        pulseFactor: Float = 1f
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (config.borderWidthDp <= 0.1f && config.neonGlowRadius <= 0.1f) return out

        val canvas = Canvas(out)
        val inset = (config.borderWidthDp * 1.5f + config.neonGlowRadius * 0.6f).coerceIn(6f, 36f)
        val path = buildShapePath(
            width = width - inset * 2f,
            height = height - inset * 2f,
            shape = config.shape,
            cornerRadiusPx = (config.cornerRadiusDp * 2.5f - inset).coerceAtLeast(0f),
            offsetX = inset,
            offsetY = inset
        )

        if (config.neonGlowRadius > 0.5f) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (config.borderWidthDp * 2.5f + 4f) * pulseFactor
                color = config.borderColorHex.toInt()
                maskFilter = BlurMaskFilter(
                    (config.neonGlowRadius * pulseFactor).coerceAtLeast(1f),
                    BlurMaskFilter.Blur.NORMAL
                )
            }
            canvas.drawPath(path, glowPaint)
        }

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (config.borderWidthDp * 2.2f) * pulseFactor
            color = config.borderColorHex.toInt()
        }
        canvas.drawPath(path, corePaint)
        return out
    }

    private fun buildShapePath(
        width: Float,
        height: Float,
        shape: WidgetShape,
        cornerRadiusPx: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): Path {
        val rect = RectF(offsetX, offsetY, offsetX + width, offsetY + height)
        val path = Path()
        when (shape) {
            WidgetShape.CIRCLE -> {
                val r = min(width, height) / 2f
                path.addCircle(rect.centerX(), rect.centerY(), r, Path.Direction.CW)
            }
            WidgetShape.ROUNDED_SQUARE -> {
                path.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
            }
            WidgetShape.SQUIRCLE -> {
                val r = min(width, height) * 0.34f
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            WidgetShape.ARCH -> {
                val archRect = RectF(rect.left, rect.top, rect.right, rect.top + rect.width())
                path.arcTo(archRect, 180f, 180f, true)
                path.lineTo(rect.right, rect.bottom)
                path.lineTo(rect.left, rect.bottom)
                path.close()
            }
            WidgetShape.HEXAGON -> {
                val cx = rect.centerX()
                val cy = rect.centerY()
                val r = min(width, height) / 2f
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60 * i - 30).toDouble())
                    val x = cx + (r * cos(angle)).toFloat()
                    val y = cy + (r * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
        }
        return path
    }

    private fun centerCropBitmap(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val scale = maxOf(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        val scaledW = (src.width * scale).toInt().coerceAtLeast(1)
        val scaledH = (src.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        val x = ((scaledW - targetW) / 2).coerceAtLeast(0)
        val y = ((scaledH - targetH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(
            scaled,
            x,
            y,
            min(targetW, scaledW - x),
            min(targetH, scaledH - y)
        )
    }
}

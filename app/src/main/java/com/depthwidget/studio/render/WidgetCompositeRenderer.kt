package com.depthwidget.studio.render

import android.graphics.*
import com.depthwidget.studio.data.*
import java.io.File
import kotlin.math.*

object WidgetCompositeRenderer {

    fun computeShadedColor(baseColorHex: Long, shade: Float): Int {
        val base = baseColorHex.toInt()
        val r = Color.red(base)
        val g = Color.green(base)
        val b = Color.blue(base)
        val s = shade.coerceIn(0f, 1f)

        return if (s <= 0.5f) {
            val factor = s / 0.5f
            Color.argb(
                255,
                (r * factor).roundToInt().coerceIn(0, 255),
                (g * factor).roundToInt().coerceIn(0, 255),
                (b * factor).roundToInt().coerceIn(0, 255)
            )
        } else {
            val factor = (s - 0.5f) / 0.5f
            Color.argb(
                255,
                (r + (255 - r) * factor).roundToInt().coerceIn(0, 255),
                (g + (255 - g) * factor).roundToInt().coerceIn(0, 255),
                (b + (255 - b) * factor).roundToInt().coerceIn(0, 255)
            )
        }
    }

    /**
     * Быстрый автоподбор 5 гармоничных цветов из фотографии (без сторонних библиотек).
     */
    fun extractPaletteColors(bitmap: Bitmap, count: Int = 5): List<Long> {
        val small = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
        val buckets = HashMap<Int, Int>()
        val hsv = FloatArray(3)

        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val px = small.getPixel(x, y)
                if (Color.alpha(px) < 180) continue
                val r = (Color.red(px) / 32) * 32 + 16
                val g = (Color.green(px) / 32) * 32 + 16
                val b = (Color.blue(px) / 32) * 32 + 16
                val quant = Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
                Color.colorToHSV(quant, hsv)
                // Чуть выше приоритет насыщенным и не слишком тёмным оттенкам
                val weight = if (hsv[1] > 0.25f && hsv[2] > 0.2f) 3 else 1
                buckets[quant] = (buckets[quant] ?: 0) + weight
            }
        }
        small.recycle()

        val sorted = buckets.entries.sortedByDescending { it.value }.map { it.key }
        val result = mutableListOf<Int>()
        for (c in sorted) {
            if (result.size >= count) break
            val tooClose = result.any { existing ->
                val dr = Color.red(c) - Color.red(existing)
                val dg = Color.green(c) - Color.green(existing)
                val db = Color.blue(c) - Color.blue(existing)
                (dr * dr + dg * dg + db * db) < 2800
            }
            if (!tooClose) result.add(c)
        }
        return result.map { (it.toLong() and 0xFFFFFFFFL) or 0xFF000000L }
    }

    fun computeSafeRenderSize(aspectRatio: Float, maxTotalPixels: Int = 260_000): Pair<Int, Int> {
        val safeRatio = aspectRatio.coerceIn(0.22f, 4.5f)
        val h = sqrt(maxTotalPixels / safeRatio).roundToInt().coerceIn(160, 860)
        val w = (h * safeRatio).roundToInt().coerceIn(160, 860)
        return w to h
    }

    /**
     * Строит Path и ограничивающий прямоугольник для любой выбранной формы виджета.
     */
    fun buildShapePath(w: Float, h: Float, cornerRadiusPx: Float, shape: WidgetShape): Pair<Path, RectF> {
        val minDim = min(w, h)
        val path = Path()
        val rect: RectF

        when (shape) {
            WidgetShape.RECTANGLE -> {
                rect = RectF(0f, 0f, w, h)
                val r = cornerRadiusPx.coerceIn(0f, minDim / 2f)
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            WidgetShape.SQUARE_1_1 -> {
                val left = (w - minDim) / 2f
                val top = (h - minDim) / 2f
                rect = RectF(left, top, left + minDim, top + minDim)
                val r = cornerRadiusPx.coerceIn(0f, minDim / 2f)
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            WidgetShape.CIRCLE -> {
                val left = (w - minDim) / 2f
                val top = (h - minDim) / 2f
                rect = RectF(left, top, left + minDim, top + minDim)
                path.addOval(rect, Path.Direction.CW)
            }
            WidgetShape.CAPSULE -> {
                rect = RectF(0f, 0f, w, h)
                val r = minDim / 2f
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
            WidgetShape.SQUIRCLE -> {
                val left = (w - minDim) / 2f
                val top = (h - minDim) / 2f
                rect = RectF(left, top, left + minDim, top + minDim)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val rad = minDim / 2f
                val n = 4.2
                val steps = 96
                for (i in 0..steps) {
                    val t = 2.0 * Math.PI * i / steps
                    val cosT = cos(t)
                    val sinT = sin(t)
                    val x = cx + rad * sign(cosT) * abs(cosT).pow(2.0 / n)
                    val y = cy + rad * sign(sinT) * abs(sinT).pow(2.0 / n)
                    if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
                    else path.lineTo(x.toFloat(), y.toFloat())
                }
                path.close()
            }
            WidgetShape.HEART -> {
                val left = (w - minDim) / 2f
                val top = (h - minDim) / 2f
                rect = RectF(left, top, left + minDim, top + minDim)
                val s = minDim
                path.moveTo(left + s * 0.50f, top + s * 0.92f)
                path.cubicTo(
                    left + s * 0.04f, top + s * 0.62f,
                    left + s * 0.02f, top + s * 0.22f,
                    left + s * 0.27f, top + s * 0.12f
                )
                path.cubicTo(
                    left + s * 0.41f, top + s * 0.06f,
                    left + s * 0.50f, top + s * 0.19f,
                    left + s * 0.50f, top + s * 0.26f
                )
                path.cubicTo(
                    left + s * 0.50f, top + s * 0.19f,
                    left + s * 0.59f, top + s * 0.06f,
                    left + s * 0.73f, top + s * 0.12f
                )
                path.cubicTo(
                    left + s * 0.98f, top + s * 0.22f,
                    left + s * 0.96f, top + s * 0.62f,
                    left + s * 0.50f, top + s * 0.92f
                )
                path.close()
            }
            WidgetShape.STAR -> {
                val left = (w - minDim) / 2f
                val top = (h - minDim) / 2f
                rect = RectF(left, top, left + minDim, top + minDim)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val outerR = minDim * 0.49f
                val innerR = minDim * 0.24f
                val points = 5
                for (i in 0 until points * 2) {
                    val r = if (i % 2 == 0) outerR else innerR
                    val angle = Math.toRadians(-90.0 + i * (360.0 / (points * 2)))
                    val x = cx + (r * cos(angle)).toFloat()
                    val y = cy + (r * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
        }
        return path to rect
    }

    /**
     * ЕДИНЫЙ рендер v2.2 (1-в-1 для превью и рабочего стола):
     * 1. Клиппинг по выбранной форме (квадрат 1:1, круг, squircle, сердце, звезда и т.д.)
     * 2. Фон: либо фото, либо полупрозрачный Liquid Glass (чтобы просвечивали обои)
     * 3. Текст: обычный или Liquid Glass текст со световым контуром
     * 4. Контровой свет (Glow) + объёмная тень за персонажем
     * 5. Вырезанный ML Kit объект
     * 6. 3D-стеклянная грань и блик строго по контуру выбранной формы
     */
    fun renderComposite(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        config: WidgetConfig,
        photoSlot: PhotoSlot?,
        bgBitmap: Bitmap?,
        fgBitmap: Bitmap?
    ): Bitmap {
        val w = widthPx.coerceAtLeast(64)
        val h = heightPx.coerceAtLeast(64)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val (shapePath, bounds) = buildShapePath(w.toFloat(), h.toFloat(), cornerRadiusPx, config.shape)

        canvas.save()
        canvas.clipPath(shapePath)

        val panX = photoSlot?.panX ?: 0f
        val panY = photoSlot?.panY ?: 0f
        val zoom = (photoSlot?.zoom ?: 1f).coerceIn(1f, 2.5f)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // СЛОЙ 1: Фон (Liquid Glass или фото)
        if (config.liquidGlassBgEnabled) {
            drawLiquidGlassBackground(canvas, bounds, config.liquidGlassTintHex, config.liquidGlassBgOpacity)
        } else if (bgBitmap != null) {
            val matrix = buildAdaptiveCropMatrix(
                srcW = bgBitmap.width.toFloat(),
                srcH = bgBitmap.height.toFloat(),
                dstRect = bounds,
                zoom = zoom,
                panX = panX,
                panY = panY
            )
            canvas.drawBitmap(bgBitmap, matrix, bitmapPaint)
        } else {
            val bgGrad = Paint().apply {
                shader = LinearGradient(
                    bounds.left, bounds.top, bounds.right, bounds.bottom,
                    Color.parseColor("#251238"),
                    Color.parseColor("#11071B"),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(bounds, bgGrad)
        }

        // СЛОЙ 2: Текст за объектом (обычный или Liquid Glass)
        val label = config.text.trim()
        if (label.isNotEmpty()) {
            drawStyledText(canvas, bounds, label, config)
        }

        // СЛОЙ 3 + 4: Вырезанный персонаж + Glow (контровой свет) + объёмная тень
        val drawCutout = (config.depthEffectEnabled || config.liquidGlassBgEnabled) && fgBitmap != null
        if (drawCutout && fgBitmap != null) {
            val fgMatrix = buildAdaptiveCropMatrix(
                srcW = fgBitmap.width.toFloat(),
                srcH = fgBitmap.height.toFloat(),
                dstRect = bounds,
                zoom = zoom,
                panX = panX,
                panY = panY
            )

            val needMask = config.subjectShadowEnabled || config.subjectGlowEnabled
            if (needMask) {
                val transformedFg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val fgCanvas = Canvas(transformedFg)
                fgCanvas.drawBitmap(fgBitmap, fgMatrix, bitmapPaint)

                val minDim = min(bounds.width(), bounds.height())
                val alphaMask = transformedFg.extractAlpha()

                // 3a. Контровой свет / свечение (Glow) за персонажем
                if (config.subjectGlowEnabled) {
                    val glowBlur = (minDim * 0.085f * config.subjectGlowRadius.coerceIn(0.1f, 1f))
                        .coerceAtLeast(2f)
                    val glowAlpha = (235f * config.subjectGlowIntensity.coerceIn(0f, 1f))
                        .roundToInt().coerceIn(0, 245)
                    val baseGlow = config.subjectGlowColorHex.toInt()
                    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(glowAlpha, Color.red(baseGlow), Color.green(baseGlow), Color.blue(baseGlow))
                        maskFilter = BlurMaskFilter(glowBlur, BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.drawBitmap(alphaMask, 0f, 0f, glowPaint)
                }

                // 3b. Объёмная тень на текст и фон
                if (config.subjectShadowEnabled) {
                    val blurPx = (minDim * 0.065f * config.subjectShadowBlur.coerceIn(0.05f, 1f))
                        .coerceAtLeast(1.5f)
                    val shiftPx = minDim * 0.038f * config.subjectShadowOffset.coerceIn(0f, 1f)
                    val shadowAlpha = (220f * config.subjectShadowIntensity.coerceIn(0f, 1f))
                        .roundToInt().coerceIn(0, 235)
                    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(shadowAlpha, 0, 0, 0)
                        maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.drawBitmap(alphaMask, shiftPx * 0.45f, shiftPx, shadowPaint)
                }

                // 4. Сам персонаж поверх
                canvas.drawBitmap(transformedFg, 0f, 0f, bitmapPaint)
                alphaMask.recycle()
                transformedFg.recycle()
            } else {
                canvas.drawBitmap(fgBitmap, fgMatrix, bitmapPaint)
            }
        }

        // СЛОЙ 5: 3D-грань и блик стекла строго по контуру shapePath
        if (config.bevel3dEnabled) {
            draw3dGlassBevel(
                canvas = canvas,
                shapePath = shapePath,
                bounds = bounds,
                intensity = config.bevel3dIntensity.coerceIn(0f, 1f),
                thickness = config.bevel3dThickness.coerceIn(0.1f, 1f),
                gloss = config.bevel3dGloss.coerceIn(0f, 1f)
            )
        }

        canvas.restore()
        return output
    }

    private fun drawLiquidGlassBackground(canvas: Canvas, bounds: RectF, tintHex: Long, opacity: Float) {
        val base = tintHex.toInt()
        val r = Color.red(base)
        val g = Color.green(base)
        val b = Color.blue(base)
        val op = opacity.coerceIn(0.08f, 0.75f)

        val topAlpha = ((op + 0.14f) * 255f).roundToInt().coerceIn(18, 215)
        val midAlpha = (op * 255f).roundToInt().coerceIn(10, 190)
        val botAlpha = ((op * 0.65f) * 255f).roundToInt().coerceIn(8, 175)

        val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                intArrayOf(
                    Color.argb(topAlpha, min(255, r + 35), min(255, g + 35), min(255, b + 35)),
                    Color.argb(midAlpha, r, g, b),
                    Color.argb(botAlpha, max(0, r - 25), max(0, g - 25), max(0, b - 25))
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(bounds, glassPaint)

        // Внутренний мягкий стеклянный блик в верхней трети
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                bounds.left + bounds.width() * 0.25f,
                bounds.top + bounds.height() * 0.18f,
                max(bounds.width(), bounds.height()) * 0.75f,
                Color.argb((75f * (0.4f + op)).roundToInt().coerceIn(20, 115), 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(bounds, sheenPaint)
    }

    private fun draw3dGlassBevel(
        canvas: Canvas,
        shapePath: Path,
        bounds: RectF,
        intensity: Float,
        thickness: Float,
        gloss: Float
    ) {
        val minDim = min(bounds.width(), bounds.height())

        if (gloss > 0.01f) {
            val topAlpha = (62f * gloss * (0.4f + 0.6f * intensity)).roundToInt().coerceIn(0, 95)
            val botAlpha = (65f * gloss * (0.4f + 0.6f * intensity)).roundToInt().coerceIn(0, 105)
            val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    bounds.left, bounds.top, bounds.right * 0.9f, bounds.bottom,
                    intArrayOf(
                        Color.argb(topAlpha, 255, 255, 255),
                        Color.argb(0, 255, 255, 255),
                        Color.argb(0, 0, 0, 0),
                        Color.argb(botAlpha, 0, 0, 0)
                    ),
                    floatArrayOf(0f, 0.38f, 0.66f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(bounds, surfacePaint)
        }

        val rimWidth = (minDim * (0.010f + 0.022f * thickness)).coerceIn(2.5f, 18f)

        // Внутренняя тень по контуру формы
        val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimWidth * 2.5f
            color = Color.argb((80f * intensity).roundToInt().coerceIn(0, 105), 0, 0, 0)
            maskFilter = BlurMaskFilter(rimWidth * 1.3f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(shapePath, innerShadowPaint)

        // Мягкое свечение фаски
        val softRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimWidth * 1.9f
            maskFilter = BlurMaskFilter(rimWidth * 0.8f, BlurMaskFilter.Blur.NORMAL)
            shader = LinearGradient(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                intArrayOf(
                    Color.argb((160f * intensity).roundToInt().coerceIn(0, 195), 255, 255, 255),
                    Color.argb((25f * intensity).roundToInt().coerceIn(0, 60), 255, 255, 255),
                    Color.argb((12f * intensity).roundToInt().coerceIn(0, 40), 255, 255, 255),
                    Color.argb((115f * intensity).roundToInt().coerceIn(0, 155), 235, 220, 255)
                ),
                floatArrayOf(0f, 0.30f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(shapePath, softRimPaint)

        // Чёткая световая 3D-грань по краю любой формы
        val crispRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (rimWidth * 0.95f).coerceAtLeast(2.2f)
            shader = LinearGradient(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                intArrayOf(
                    Color.argb((235f * intensity).roundToInt().coerceIn(0, 245), 255, 255, 255),
                    Color.argb((65f * intensity).roundToInt().coerceIn(0, 120), 255, 255, 255),
                    Color.argb((20f * intensity).roundToInt().coerceIn(0, 60), 255, 255, 255),
                    Color.argb((55f * intensity).roundToInt().coerceIn(0, 105), 255, 255, 255),
                    Color.argb((180f * intensity).roundToInt().coerceIn(0, 215), 245, 235, 255)
                ),
                floatArrayOf(0f, 0.24f, 0.50f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(shapePath, crispRimPaint)
    }

    private fun buildAdaptiveCropMatrix(
        srcW: Float,
        srcH: Float,
        dstRect: RectF,
        zoom: Float,
        panX: Float,
        panY: Float
    ): Matrix {
        val dstW = dstRect.width()
        val dstH = dstRect.height()
        val baseScale = max(dstW / srcW, dstH / srcH)
        val totalScale = baseScale * zoom
        val drawnW = srcW * totalScale
        val drawnH = srcH * totalScale

        val maxShiftX = max(0f, (drawnW - dstW) / 2f)
        val maxShiftY = max(0f, (drawnH - dstH) / 2f)

        val dx = dstRect.left + (dstW - drawnW) / 2f + panX.coerceIn(-1f, 1f) * maxShiftX
        val dy = dstRect.top + (dstH - drawnH) / 2f + panY.coerceIn(-1f, 1f) * maxShiftY

        return Matrix().apply {
            setScale(totalScale, totalScale)
            postTranslate(dx, dy)
        }
    }

    private fun drawStyledText(
        canvas: Canvas,
        bounds: RectF,
        text: String,
        config: WidgetConfig
    ) {
        val w = bounds.width()
        val h = bounds.height()
        val minDim = min(w, h)
        val desiredSize = (minDim * config.textSizeFraction.coerceIn(0.10f, 0.42f))
            .coerceAtLeast(16f)

        val tf = resolveTypeface(config)
        val baseColor = computeShadedColor(config.baseColorHex, config.colorShade)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = baseColor
            textSize = desiredSize
            typeface = tf
            textScaleX = if (config.customFontPath == null && config.fontStyle == WidgetFontStyle.HEAVY_WIDE) 1.08f else 1.0f
        }

        val horizontalMargin = w * 0.08f
        val maxAvailableWidth = (w - horizontalMargin * 2f).coerceAtLeast(10f)
        val measuredWidth = paint.measureText(text)
        if (measuredWidth > maxAvailableWidth && measuredWidth > 0f) {
            paint.textSize = paint.textSize * (maxAvailableWidth / measuredWidth)
        }

        val fm = paint.fontMetrics
        val textHeight = fm.descent - fm.ascent

        val x: Float = when (config.layoutPreset) {
            TextLayoutPreset.TOP_CENTER, TextLayoutPreset.BOTTOM_CENTER -> {
                paint.textAlign = Paint.Align.CENTER
                bounds.left + w / 2f
            }
            TextLayoutPreset.TOP_LEFT, TextLayoutPreset.BOTTOM_LEFT -> {
                paint.textAlign = Paint.Align.LEFT
                bounds.left + horizontalMargin
            }
            TextLayoutPreset.TOP_RIGHT, TextLayoutPreset.BOTTOM_RIGHT -> {
                paint.textAlign = Paint.Align.RIGHT
                bounds.right - horizontalMargin
            }
        }

        val topMargin = h * 0.06f
        val bottomMargin = h * 0.07f
        val extraShift = h * config.textVerticalOffset.coerceIn(-0.25f, 0.25f)

        val baselineY: Float = when (config.layoutPreset) {
            TextLayoutPreset.TOP_CENTER, TextLayoutPreset.TOP_LEFT, TextLayoutPreset.TOP_RIGHT -> {
                (bounds.top + topMargin - fm.ascent) + extraShift
            }
            TextLayoutPreset.BOTTOM_CENTER, TextLayoutPreset.BOTTOM_LEFT, TextLayoutPreset.BOTTOM_RIGHT -> {
                (bounds.bottom - bottomMargin - fm.descent) + extraShift
            }
        }.coerceIn(bounds.top - fm.ascent + 2f, bounds.bottom - fm.descent - 2f)

        val clampedY = if (textHeight > h) bounds.centerY() - (fm.ascent + fm.descent) / 2f else baselineY

        if (config.liquidGlassTextEnabled) {
            // 1. Мягкая тень под стеклянными буквами
            val shadowPaint = Paint(paint).apply {
                color = Color.argb(95, 0, 0, 0)
                maskFilter = BlurMaskFilter(minDim * 0.022f, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawText(text, x, clampedY + minDim * 0.012f, shadowPaint)

            // 2. Полупрозрачная стеклянная заливка с вертикальным бликом
            val fillPaint = Paint(paint).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, clampedY + fm.ascent, 0f, clampedY + fm.descent,
                    intArrayOf(
                        Color.argb(175, 255, 255, 255),
                        Color.argb(95, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)),
                        Color.argb(135, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawText(text, x, clampedY, fillPaint)

            // 3. Чёткий световой контур стекла по краям букв
            val rimPaint = Paint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = (paint.textSize * 0.032f).coerceIn(1.2f, 4.5f)
                shader = LinearGradient(
                    0f, clampedY + fm.ascent, 0f, clampedY + fm.descent,
                    Color.argb(235, 255, 255, 255),
                    Color.argb(120, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawText(text, x, clampedY, rimPaint)
        } else {
            paint.setShadowLayer(minDim * 0.025f, 0f, minDim * 0.012f, Color.argb(120, 0, 0, 0))
            canvas.drawText(text, x, clampedY, paint)
        }
    }

    private fun resolveTypeface(config: WidgetConfig): Typeface {
        val customPath = config.customFontPath
        if (!customPath.isNullOrBlank()) {
            val file = File(customPath)
            if (file.exists()) {
                runCatching { return Typeface.createFromFile(file) }
            }
        }
        return when (config.fontStyle) {
            WidgetFontStyle.SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, 700, false)
            WidgetFontStyle.HEAVY_WIDE -> Typeface.create(Typeface.SANS_SERIF, 900, false)
            WidgetFontStyle.SERIF -> Typeface.create(Typeface.SERIF, 700, false)
            WidgetFontStyle.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
    }
}

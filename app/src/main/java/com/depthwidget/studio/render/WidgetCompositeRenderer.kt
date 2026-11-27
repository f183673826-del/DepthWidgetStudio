package com.depthwidget.studio.render

import android.graphics.*
import com.depthwidget.studio.data.PhotoSlot
import com.depthwidget.studio.data.TextLayoutPreset
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetFontStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

    fun computeSafeRenderSize(aspectRatio: Float, maxTotalPixels: Int = 300_000): Pair<Int, Int> {
        val safeRatio = aspectRatio.coerceIn(0.22f, 4.5f)
        val h = sqrt(maxTotalPixels / safeRatio).roundToInt().coerceIn(160, 900)
        val w = (h * safeRatio).roundToInt().coerceIn(160, 900)
        return w to h
    }

    /**
     * ЕДИНЫЙ рендер (1-в-1 для превью и рабочего стола):
     * 1. Адаптивный фон (без полос и растягивания)
     * 2. Текст за объектом
     * 3. Объёмная 3D-тень от вырезанного персонажа (ложится прямо на текст и фон)
     * 4. Вырезанный ML Kit объект поверх текста и тени
     * 5. 3D-эффект стеклянной грани / фаски и объёмного блика по контуру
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

        val panX = photoSlot?.panX ?: 0f
        val panY = photoSlot?.panY ?: 0f
        val zoom = (photoSlot?.zoom ?: 1f).coerceIn(1f, 2.5f)

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // СЛОЙ 1: Фон
        if (bgBitmap != null) {
            val matrix = buildAdaptiveCropMatrix(
                srcW = bgBitmap.width.toFloat(),
                srcH = bgBitmap.height.toFloat(),
                dstW = w.toFloat(),
                dstH = h.toFloat(),
                zoom = zoom,
                panX = panX,
                panY = panY
            )
            canvas.drawBitmap(bgBitmap, matrix, bitmapPaint)
        } else {
            val bgGrad = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    Color.parseColor("#251238"),
                    Color.parseColor("#11071B"),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgGrad)
        }

        // СЛОЙ 2: Текст за объектом
        val label = config.text.trim()
        if (label.isNotEmpty()) {
            drawStyledText(canvas, w.toFloat(), h.toFloat(), label, config)
        }

        // СЛОЙ 3 + 4: Объёмная тень + вырезанный персонаж (Depth Effect)
        if (config.depthEffectEnabled && fgBitmap != null) {
            val fgMatrix = buildAdaptiveCropMatrix(
                srcW = fgBitmap.width.toFloat(),
                srcH = fgBitmap.height.toFloat(),
                dstW = w.toFloat(),
                dstH = h.toFloat(),
                zoom = zoom,
                panX = panX,
                panY = panY
            )

            if (config.subjectShadowEnabled) {
                // Рендерим трансформированный передний слой во временный буфер для точной маски тени
                val transformedFg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val fgCanvas = Canvas(transformedFg)
                fgCanvas.drawBitmap(fgBitmap, fgMatrix, bitmapPaint)

                val minDim = min(w, h).toFloat()
                val alphaMask = transformedFg.extractAlpha()
                val blurPx = (minDim * 0.065f * config.subjectShadowBlur.coerceIn(0.05f, 1f))
                    .coerceAtLeast(1.5f)
                val shiftPx = minDim * 0.038f * config.subjectShadowOffset.coerceIn(0f, 1f)
                val shadowAlpha = (220f * config.subjectShadowIntensity.coerceIn(0f, 1f))
                    .roundToInt().coerceIn(0, 235)

                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(shadowAlpha, 0, 0, 0)
                    maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                }

                // Тень ложится между текстом и персонажем, создавая эффект физического отрыва слоя
                canvas.drawBitmap(alphaMask, shiftPx * 0.45f, shiftPx, shadowPaint)
                canvas.drawBitmap(transformedFg, 0f, 0f, bitmapPaint)

                alphaMask.recycle()
                transformedFg.recycle()
            } else {
                canvas.drawBitmap(fgBitmap, fgMatrix, bitmapPaint)
            }
        }

        // СЛОЙ 5: 3D-эффект стеклянной фаски и объёмного блика по граням (0% расхода батареи)
        if (config.bevel3dEnabled) {
            draw3dGlassBevel(
                canvas = canvas,
                w = w.toFloat(),
                h = h.toFloat(),
                cornerRadiusPx = cornerRadiusPx.coerceIn(0f, min(w, h) / 2f),
                intensity = config.bevel3dIntensity.coerceIn(0f, 1f),
                thickness = config.bevel3dThickness.coerceIn(0.1f, 1f),
                gloss = config.bevel3dGloss.coerceIn(0f, 1f)
            )
        }

        return output
    }

    /**
     * Рисует многослойную 3D-стеклянную кромку (как в HyperOS / Liquid Glass):
     * - лёгкий диагональный объёмный блик стекла по поверхности
     * - внутреннюю мягкую преломляющую фаску
     * - чёткую световую 3D-грань (максимальный блик сверху-слева и вторичное отражение снизу-справа)
     */
    private fun draw3dGlassBevel(
        canvas: Canvas,
        w: Float,
        h: Float,
        cornerRadiusPx: Float,
        intensity: Float,
        thickness: Float,
        gloss: Float
    ) {
        val minDim = min(w, h)
        val clipPath = Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        }

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Объёмный блик стеклянной линзы по поверхности (настраивается ползунком «Блик»)
        if (gloss > 0.01f) {
            val topAlpha = (62f * gloss * (0.4f + 0.6f * intensity)).roundToInt().coerceIn(0, 95)
            val botAlpha = (70f * gloss * (0.4f + 0.6f * intensity)).roundToInt().coerceIn(0, 110)
            val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w * 0.85f, h * 0.95f,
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
            canvas.drawRect(0f, 0f, w, h, surfacePaint)
        }

        // 2. Тонкая внутренняя тень по периметру (создаёт глубину под стеклянной гранью)
        val rimWidth = (minDim * (0.008f + 0.020f * thickness)).coerceIn(2f, 16f)
        val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimWidth * 2.4f
            color = Color.argb((85f * intensity).roundToInt().coerceIn(0, 110), 0, 0, 0)
            maskFilter = BlurMaskFilter(rimWidth * 1.4f, BlurMaskFilter.Blur.NORMAL)
        }
        val shadowRect = RectF(rimWidth * 0.9f, rimWidth * 0.9f, w - rimWidth * 0.9f, h - rimWidth * 0.9f)
        canvas.drawRoundRect(
            shadowRect,
            (cornerRadiusPx - rimWidth * 0.6f).coerceAtLeast(0f),
            (cornerRadiusPx - rimWidth * 0.6f).coerceAtLeast(0f),
            innerShadowPaint
        )

        // 3. Мягкая световая фаска (внутреннее свечение грани)
        val softRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimWidth * 1.85f
            maskFilter = BlurMaskFilter(rimWidth * 0.9f, BlurMaskFilter.Blur.NORMAL)
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    Color.argb((155f * intensity).roundToInt().coerceIn(0, 190), 255, 255, 255),
                    Color.argb((25f * intensity).roundToInt().coerceIn(0, 60), 255, 255, 255),
                    Color.argb((12f * intensity).roundToInt().coerceIn(0, 40), 255, 255, 255),
                    Color.argb((110f * intensity).roundToInt().coerceIn(0, 150), 235, 220, 255)
                ),
                floatArrayOf(0f, 0.30f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val softInset = rimWidth * 0.65f
        canvas.drawRoundRect(
            RectF(softInset, softInset, w - softInset, h - softInset),
            (cornerRadiusPx - softInset).coerceAtLeast(0f),
            (cornerRadiusPx - softInset).coerceAtLeast(0f),
            softRimPaint
        )

        // 4. Чёткий 3D-блик по самому краю стекла (как на скрине с Октавией)
        val crispStroke = (rimWidth * 0.68f).coerceAtLeast(1.8f)
        val crispInset = crispStroke * 0.55f
        val crispRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = crispStroke
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    Color.argb((235f * intensity).roundToInt().coerceIn(0, 245), 255, 255, 255),
                    Color.argb((65f * intensity).roundToInt().coerceIn(0, 120), 255, 255, 255),
                    Color.argb((20f * intensity).roundToInt().coerceIn(0, 60), 255, 255, 255),
                    Color.argb((50f * intensity).roundToInt().coerceIn(0, 100), 255, 255, 255),
                    Color.argb((175f * intensity).roundToInt().coerceIn(0, 210), 245, 235, 255)
                ),
                floatArrayOf(0f, 0.24f, 0.50f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(
            RectF(crispInset, crispInset, w - crispInset, h - crispInset),
            (cornerRadiusPx - crispInset).coerceAtLeast(0f),
            (cornerRadiusPx - crispInset).coerceAtLeast(0f),
            crispRimPaint
        )

        canvas.restore()
    }

    private fun buildAdaptiveCropMatrix(
        srcW: Float,
        srcH: Float,
        dstW: Float,
        dstH: Float,
        zoom: Float,
        panX: Float,
        panY: Float
    ): Matrix {
        val baseScale = max(dstW / srcW, dstH / srcH)
        val totalScale = baseScale * zoom
        val drawnW = srcW * totalScale
        val drawnH = srcH * totalScale

        val maxShiftX = max(0f, (drawnW - dstW) / 2f)
        val maxShiftY = max(0f, (drawnH - dstH) / 2f)

        val dx = (dstW - drawnW) / 2f + panX.coerceIn(-1f, 1f) * maxShiftX
        val dy = (dstH - drawnH) / 2f + panY.coerceIn(-1f, 1f) * maxShiftY

        return Matrix().apply {
            setScale(totalScale, totalScale)
            postTranslate(dx, dy)
        }
    }

    private fun drawStyledText(
        canvas: Canvas,
        w: Float,
        h: Float,
        text: String,
        config: WidgetConfig
    ) {
        val minDim = min(w, h)
        val desiredSize = (minDim * config.textSizeFraction.coerceIn(0.10f, 0.42f))
            .coerceAtLeast(16f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = computeShadedColor(config.baseColorHex, config.colorShade)
            textSize = desiredSize
            typeface = resolveTypeface(config.fontStyle)
            textScaleX = if (config.fontStyle == WidgetFontStyle.HEAVY_WIDE) 1.08f else 1.0f
            setShadowLayer(minDim * 0.025f, 0f, minDim * 0.012f, Color.argb(120, 0, 0, 0))
        }

        val horizontalMargin = w * 0.07f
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
                w / 2f
            }
            TextLayoutPreset.TOP_LEFT, TextLayoutPreset.BOTTOM_LEFT -> {
                paint.textAlign = Paint.Align.LEFT
                horizontalMargin
            }
            TextLayoutPreset.TOP_RIGHT, TextLayoutPreset.BOTTOM_RIGHT -> {
                paint.textAlign = Paint.Align.RIGHT
                w - horizontalMargin
            }
        }

        val topMargin = h * 0.055f
        val bottomMargin = h * 0.07f
        val extraShift = h * config.textVerticalOffset.coerceIn(-0.25f, 0.25f)

        val baselineY: Float = when (config.layoutPreset) {
            TextLayoutPreset.TOP_CENTER, TextLayoutPreset.TOP_LEFT, TextLayoutPreset.TOP_RIGHT -> {
                (topMargin - fm.ascent) + extraShift
            }
            TextLayoutPreset.BOTTOM_CENTER, TextLayoutPreset.BOTTOM_LEFT, TextLayoutPreset.BOTTOM_RIGHT -> {
                (h - bottomMargin - fm.descent) + extraShift
            }
        }.coerceIn(-fm.ascent + 2f, h - fm.descent - 2f)

        val clampedY = if (textHeight > h) h / 2f - (fm.ascent + fm.descent) / 2f else baselineY
        canvas.drawText(text, x, clampedY, paint)
    }

    private fun resolveTypeface(style: WidgetFontStyle): Typeface {
        return when (style) {
            WidgetFontStyle.SANS_BOLD -> Typeface.create(Typeface.SANS_SERIF, 700, false)
            WidgetFontStyle.HEAVY_WIDE -> Typeface.create(Typeface.SANS_SERIF, 900, false)
            WidgetFontStyle.SERIF -> Typeface.create(Typeface.SERIF, 700, false)
            WidgetFontStyle.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
    }
}

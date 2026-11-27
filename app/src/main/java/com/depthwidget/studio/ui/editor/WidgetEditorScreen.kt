package com.depthwidget.studio.ui.editor

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.depthwidget.studio.data.*
import com.depthwidget.studio.ml.SubjectSegmenterHelper
import com.depthwidget.studio.render.WidgetCompositeRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt

data class InstalledAppItem(val label: String, val packageName: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetEditorScreen(
    selectedWidgetId: Int,
    existingWidgetIds: List<Int>,
    onSelectWidgetId: (Int) -> Unit,
    initialConfig: WidgetConfig,
    repo: WidgetRepository,
    onDone: (WidgetConfig) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val segmenter = remember { SubjectSegmenterHelper(context) }

    var config by remember(selectedWidgetId) { mutableStateOf(initialConfig) }
    var isProcessingMl by remember { mutableStateOf(false) }
    var mlStatusText by remember { mutableStateOf<String?>(null) }
    var extractedPalette by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showAppPicker by remember { mutableStateOf(false) }
    var hasCustomPreset by remember { mutableStateOf(repo.loadCustomPreset() != null) }

    val bitmapCache = remember { mutableStateMapOf<String, Bitmap>() }

    LaunchedEffect(config.photos) {
        withContext(Dispatchers.IO) {
            config.photos.forEach { slot ->
                if (!bitmapCache.containsKey(slot.imagePath)) {
                    repo.loadBitmap(slot.imagePath)?.let { bitmapCache[slot.imagePath] = it }
                }
                val fgPath = slot.cutoutPath
                if (fgPath != null && !bitmapCache.containsKey(fgPath)) {
                    repo.loadBitmap(fgPath)?.let { bitmapCache[fgPath] = it }
                }
            }
        }
    }

    // Выбор фото (до 12)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12)
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingMl = true
            mlStatusText = "Вырезание объекта (ML Kit)..."

            val remaining = (12 - config.photos.size).coerceAtLeast(0)
            val toImport = uris.take(remaining)
            val addedSlots = mutableListOf<PhotoSlot>()

            for (uri in toImport) {
                val decoded = withContext(Dispatchers.IO) {
                    decodeScaledBitmap(context, uri, maxDim = 1024)
                } ?: continue

                val slotId = UUID.randomUUID().toString().take(8)
                val bgPath = withContext(Dispatchers.IO) {
                    repo.saveBitmap("img_${slotId}.png", decoded)
                }
                bitmapCache[bgPath] = decoded

                val segResult = segmenter.extractForeground(decoded)
                var fgPath: String? = null
                if (segResult.foreground != null) {
                    fgPath = withContext(Dispatchers.IO) {
                        repo.saveBitmap("fg_${slotId}.png", segResult.foreground)
                    }
                    bitmapCache[fgPath] = segResult.foreground
                    mlStatusText = "Эффект глубины готов ✓"
                } else if (segResult.errorMessage != null) {
                    mlStatusText = "ML Kit: ${segResult.errorMessage}"
                }

                addedSlots.add(PhotoSlot(id = slotId, imagePath = bgPath, cutoutPath = fgPath))
            }

            if (addedSlots.isNotEmpty()) {
                val newList = (config.photos + addedSlots).take(12)
                config = config.copy(
                    photos = newList,
                    activePhotoIndex = newList.lastIndex
                )
            }
            isProcessingMl = false
        }
    }

    // Импорт своего шрифта (.ttf / .otf)
    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val fileName = queryFileName(context, uri) ?: "custom_font.ttf"
            val savedPath = withContext(Dispatchers.IO) {
                repo.importFont(uri, fileName)
            }
            if (savedPath != null) {
                config = config.copy(
                    customFontPath = savedPath,
                    customFontName = fileName.substringBeforeLast(".")
                )
                Toast.makeText(context, "Шрифт «$fileName» загружен!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Не удалось загрузить файл шрифта", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Интерактивный размер в превью (1×1..4×4)
    val cellSizeDp = 60.dp
    val cellSizePx = with(density) { cellSizeDp.toPx() }
    var isResizing by remember { mutableStateOf(false) }
    var liveWidthPx by remember { mutableFloatStateOf(config.gridCols * cellSizePx) }
    var liveHeightPx by remember { mutableFloatStateOf(config.gridRows * cellSizePx) }

    LaunchedEffect(config.gridCols, config.gridRows, isResizing) {
        if (!isResizing) {
            liveWidthPx = config.gridCols * cellSizePx
            liveHeightPx = config.gridRows * cellSizePx
        }
    }

    val targetWidthDp: Dp = if (isResizing) with(density) { liveWidthPx.toDp() } else cellSizeDp * config.gridCols
    val targetHeightDp: Dp = if (isResizing) with(density) { liveHeightPx.toDp() } else cellSizeDp * config.gridRows

    val animatedWidthDp by animateDpAsState(
        targetValue = targetWidthDp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "widgetWidth"
    )
    val animatedHeightDp by animateDpAsState(
        targetValue = targetHeightDp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "widgetHeight"
    )

    val previewRatio = (animatedWidthDp.value / animatedHeightDp.value).coerceIn(0.25f, 4f)
    val activeSlot = config.activePhoto
    val activeBgBmp = activeSlot?.imagePath?.let { bitmapCache[it] }
    val activeFgBmp = activeSlot?.cutoutPath?.let { bitmapCache[it] }

    val previewBitmap = remember(
        previewRatio,
        animatedWidthDp,
        config,
        activeSlot,
        activeBgBmp,
        activeFgBmp
    ) {
        val (rw, rh) = WidgetCompositeRenderer.computeSafeRenderSize(previewRatio, maxTotalPixels = 210_000)
        val pxPerDp = rw / animatedWidthDp.value.coerceAtLeast(1f)
        val cornerPx = (config.cornerStyle.radiusDp * pxPerDp).coerceAtMost(min(rw, rh) / 2f)
        WidgetCompositeRenderer.renderComposite(
            widthPx = rw,
            heightPx = rh,
            cornerRadiusPx = cornerPx,
            config = config,
            photoSlot = activeSlot,
            bgBitmap = activeBgBmp,
            fgBitmap = activeFgBmp
        )
    }

    val colorPresetsRow1 = listOf(
        0xFFFFFFFFL, 0xFF3B66F5L, 0xFF5D6BF8L, 0xFF8AAEF8L, 0xFFA2E8F8L, 0xFFD9A7FFL, 0xFFFF80D5L
    )
    val colorPresetsRow2 = listOf(
        0xFFFF5252L, 0xFFFF8A50L, 0xFFFFE57FL, 0xFFC5F588L, 0xFF69F0AEL, 0xFFBDBDBDL, 0xFF424242L
    )

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelect = { app ->
                config = config.copy(
                    tapMode = WidgetTapMode.LAUNCH_APP,
                    launchPackageName = app.packageName,
                    launchAppLabel = app.label
                )
                showAppPicker = false
            }
        )
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Depth Studio v2.2", fontWeight = FontWeight.SemiBold) }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = { onDone(config) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        val btnLabel = if (selectedWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                            "Создать / Закрепить виджет"
                        } else {
                            "Сохранить для Виджета #$selectedWidgetId"
                        }
                        Text(btnLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ==========================================================
            // ПЕРЕКЛЮЧАТЕЛЬ НЕСКОЛЬКИХ ВИДЖЕТОВ
            // ==========================================================
            if (existingWidgetIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    existingWidgetIds.forEachIndexed { idx, id ->
                        FilterChip(
                            selected = selectedWidgetId == id,
                            onClick = { onSelectWidgetId(id) },
                            label = { Text("Виджет ${idx + 1} (#$id)") }
                        )
                    }
                    FilterChip(
                        selected = selectedWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID,
                        onClick = { onSelectWidgetId(AppWidgetManager.INVALID_APPWIDGET_ID) },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Новый") }
                    )
                }
            }

            // ==========================================================
            // СЦЕНА ПРЕДПРОСМОТРА (с градиентными «обоями» для Liquid Glass!)
            // ==========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(292.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        if (config.liquidGlassBgEnabled) {
                            Brush.linearGradient(
                                listOf(Color(0xFF1F1235), Color(0xFF4A2574), Color(0xFF1B3A5C))
                            )
                        } else {
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                )
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(cellSizeDp * 4)) {
                    val step = size.width / 4f
                    val dotColor = Color.White.copy(alpha = if (isResizing) 0.45f else 0.14f)
                    for (r in 0 until 4) {
                        for (c in 0 until 4) {
                            drawCircle(
                                color = dotColor,
                                radius = if (isResizing) 5f else 3f,
                                center = Offset(c * step + step / 2f, r * step + step / 2f)
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                ) {
                    val colsNow = (liveWidthPx / cellSizePx).roundToInt().coerceIn(1, 4)
                    val rowsNow = (liveHeightPx / cellSizePx).roundToInt().coerceIn(1, 4)
                    Text(
                        text = "${colsNow}×${rowsNow} • ${config.shape.label} • Тяни уголок ↘",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                if (activeSlot != null && (activeSlot.zoom > 1.02f || activeSlot.panX != 0f || activeSlot.panY != 0f)) {
                    FilledTonalIconButton(
                        onClick = {
                            config = updateActiveSlot(config) { it.copy(zoom = 1f, panX = 0f, panY = 0f) }
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(34.dp)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Сбросить кадр", modifier = Modifier.size(18.dp))
                    }
                }

                Box(modifier = Modifier.size(animatedWidthDp, animatedHeightDp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(activeSlot?.id, animatedWidthDp, animatedHeightDp) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    if (activeSlot == null) return@detectTransformGestures
                                    val newZoom = (activeSlot.zoom * zoomChange).coerceIn(1f, 2.5f)
                                    val sens = 1.6f / maxOf(size.width, size.height, 1).toFloat()
                                    val newPanX = (activeSlot.panX + pan.x * sens).coerceIn(-1f, 1f)
                                    val newPanY = (activeSlot.panY + pan.y * sens).coerceIn(-1f, 1f)
                                    config = updateActiveSlot(config) {
                                        it.copy(zoom = newZoom, panX = newPanX, panY = newPanY)
                                    }
                                }
                            }
                    ) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "Widget Preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )

                        if (isProcessingMl) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }
                    }

                    // Уголок растягивания
                    val accentColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 12.dp, y = 12.dp)
                            .size(40.dp)
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { isResizing = true },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        liveWidthPx = (liveWidthPx + dragAmount.x * 1.45f)
                                            .coerceIn(cellSizePx * 0.85f, cellSizePx * 4.15f)
                                        liveHeightPx = (liveHeightPx + dragAmount.y * 1.45f)
                                            .coerceIn(cellSizePx * 0.85f, cellSizePx * 4.15f)
                                    },
                                    onDragEnd = {
                                        val snappedCols = (liveWidthPx / cellSizePx).roundToInt().coerceIn(1, 4)
                                        val snappedRows = (liveHeightPx / cellSizePx).roundToInt().coerceIn(1, 4)
                                        isResizing = false
                                        config = config.copy(gridCols = snappedCols, gridRows = snappedRows)
                                    },
                                    onDragCancel = { isResizing = false }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(26.dp)) {
                            val stroke = 7f
                            drawLine(accentColor, Offset(size.width * 0.8f, size.height * 0.25f), Offset(size.width * 0.8f, size.height * 0.8f), stroke, StrokeCap.Round)
                            drawLine(accentColor, Offset(size.width * 0.25f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.8f), stroke, StrokeCap.Round)
                        }
                    }
                }
            }

            // ==========================================================
            // ПРЕСЕТЫ СТИЛЯ В ОДИН ТАП + СОХРАНИТЬ СВОЙ
            // ==========================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = {
                        config = config.copy(
                            liquidGlassBgEnabled = true,
                            liquidGlassTextEnabled = true,
                            bevel3dEnabled = true,
                            bevel3dIntensity = 0.8f,
                            bevel3dGloss = 0.5f,
                            subjectShadowEnabled = true,
                            subjectGlowEnabled = false
                        )
                    },
                    label = { Text("Liquid Glass") }
                )
                AssistChip(
                    onClick = {
                        config = config.copy(
                            liquidGlassBgEnabled = false,
                            liquidGlassTextEnabled = false,
                            subjectGlowEnabled = true,
                            subjectGlowIntensity = 0.85f,
                            subjectGlowRadius = 0.65f,
                            bevel3dEnabled = true,
                            bevel3dIntensity = 0.7f,
                            subjectShadowEnabled = true
                        )
                    },
                    label = { Text("Neon Glow") }
                )
                AssistChip(
                    onClick = {
                        config = config.copy(
                            liquidGlassBgEnabled = false,
                            liquidGlassTextEnabled = false,
                            subjectGlowEnabled = false,
                            bevel3dEnabled = false,
                            subjectShadowEnabled = false
                        )
                    },
                    label = { Text("Minimal") }
                )
                if (hasCustomPreset) {
                    AssistChip(
                        onClick = {
                            repo.loadCustomPreset()?.let { p ->
                                config = config.copy(
                                    liquidGlassBgEnabled = p.liquidGlassBgEnabled,
                                    liquidGlassBgOpacity = p.liquidGlassBgOpacity,
                                    liquidGlassTextEnabled = p.liquidGlassTextEnabled,
                                    subjectGlowEnabled = p.subjectGlowEnabled,
                                    subjectGlowColorHex = p.subjectGlowColorHex,
                                    subjectGlowIntensity = p.subjectGlowIntensity,
                                    subjectGlowRadius = p.subjectGlowRadius,
                                    bevel3dEnabled = p.bevel3dEnabled,
                                    bevel3dIntensity = p.bevel3dIntensity,
                                    bevel3dThickness = p.bevel3dThickness,
                                    bevel3dGloss = p.bevel3dGloss,
                                    subjectShadowEnabled = p.subjectShadowEnabled,
                                    subjectShadowIntensity = p.subjectShadowIntensity,
                                    subjectShadowBlur = p.subjectShadowBlur,
                                    subjectShadowOffset = p.subjectShadowOffset,
                                    shape = p.shape,
                                    cornerStyle = p.cornerStyle
                                )
                                Toast.makeText(context, "Свой пресет применён", Toast.LENGTH_SHORT).show()
                            }
                        },
                        label = { Text("Мой стиль") }
                    )
                }
                AssistChip(
                    onClick = {
                        repo.saveCustomPreset(config)
                        hasCustomPreset = true
                        Toast.makeText(context, "Стиль сохранён!", Toast.LENGTH_SHORT).show()
                    },
                    leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Сохранить стиль") }
                )
            }

            // ==========================================================
            // ВЫБОР ФОРМЫ И УГЛОВ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Форма виджета", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WidgetShape.entries.forEach { shape ->
                        FilterChip(
                            selected = config.shape == shape,
                            onClick = { config = config.copy(shape = shape) },
                            label = { Text(shape.label) }
                        )
                    }
                }

                if (config.shape == WidgetShape.RECTANGLE || config.shape == WidgetShape.SQUARE_1_1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CornerStyle.entries.forEach { corner ->
                            FilterChip(
                                selected = config.cornerStyle == corner,
                                onClick = { config = config.copy(cornerStyle = corner) },
                                label = { Text("Углы: ${corner.label}") }
                            )
                        }
                    }
                }
            }

            // ==========================================================
            // ЭФФЕКТЫ: ГЛУБИНА, LIQUID GLASS, GLOW, ТЕНЬ, 3D-ГРАНЬ
            // ==========================================================
            ElevatedCard(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Эффект глубины
                    ToggleRow(
                        title = "Эффект глубины (Depth)",
                        subtitle = mlStatusText,
                        checked = config.depthEffectEnabled,
                        onCheckedChange = { config = config.copy(depthEffectEnabled = it) }
                    )

                    if (activeSlot != null && activeBgBmp != null && activeFgBmp == null && !isProcessingMl) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isProcessingMl = true
                                    mlStatusText = "Вырезание объекта (ML Kit)..."
                                    val segResult = segmenter.extractForeground(activeBgBmp)
                                    if (segResult.foreground != null) {
                                        val fgPath = withContext(Dispatchers.IO) {
                                            repo.saveBitmap("fg_${activeSlot.id}.png", segResult.foreground)
                                        }
                                        bitmapCache[fgPath] = segResult.foreground
                                        config = updateActiveSlot(config) { it.copy(cutoutPath = fgPath) }
                                        mlStatusText = "Эффект глубины готов ✓"
                                    } else {
                                        mlStatusText = "ML Kit: ${segResult.errorMessage ?: "объект не найден"}"
                                    }
                                    isProcessingMl = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Повторить вырезание объекта")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // 2. Liquid Glass вместо фона
                    ToggleRow(
                        title = "Liquid Glass фон",
                        subtitle = "Полупрозрачное стекло вместо фона фото",
                        checked = config.liquidGlassBgEnabled,
                        onCheckedChange = { config = config.copy(liquidGlassBgEnabled = it) }
                    )
                    AnimatedVisibility(visible = config.liquidGlassBgEnabled) {
                        LabeledSliderRow(
                            label = "Плотность",
                            value = config.liquidGlassBgOpacity,
                            range = 0.08f..0.72f,
                            onValueChange = { config = config.copy(liquidGlassBgOpacity = it) }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // 3. Контровой свет (Glow) за персонажем
                    ToggleRow(
                        title = "Свечение за объектом (Glow)",
                        subtitle = "Цветная аура позади вырезанного персонажа",
                        checked = config.subjectGlowEnabled,
                        onCheckedChange = { config = config.copy(subjectGlowEnabled = it) }
                    )
                    AnimatedVisibility(visible = config.subjectGlowEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LabeledSliderRow("Сила", config.subjectGlowIntensity, 0.1f..1f) {
                                config = config.copy(subjectGlowIntensity = it)
                            }
                            LabeledSliderRow("Радиус", config.subjectGlowRadius, 0.15f..1f) {
                                config = config.copy(subjectGlowRadius = it)
                            }
                            ColorCircleRow(
                                colors = listOf(0xFFFFFFFFL, 0xFFD9A7FFL, 0xFFFF80D5L, 0xFF69F0AEL, 0xFF5D6BF8L, 0xFFFF5252L, 0xFFFFE57FL),
                                selectedHex = config.subjectGlowColorHex,
                                onSelect = { config = config.copy(subjectGlowColorHex = it) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // 4. Объёмная тень объекта
                    ToggleRow(
                        title = "Объёмная тень объекта",
                        subtitle = "Тень от персонажа на текст и фон",
                        checked = config.subjectShadowEnabled,
                        onCheckedChange = { config = config.copy(subjectShadowEnabled = it) }
                    )
                    AnimatedVisibility(visible = config.subjectShadowEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            LabeledSliderRow("Сила", config.subjectShadowIntensity, 0.1f..1f) {
                                config = config.copy(subjectShadowIntensity = it)
                            }
                            LabeledSliderRow("Мягкость", config.subjectShadowBlur, 0.1f..1f) {
                                config = config.copy(subjectShadowBlur = it)
                            }
                            LabeledSliderRow("Глубина", config.subjectShadowOffset, 0.0f..1f) {
                                config = config.copy(subjectShadowOffset = it)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // 5. 3D-грань и блик стекла
                    ToggleRow(
                        title = "3D-грань и блик стекла",
                        subtitle = "Повторяет выбранную форму виджета",
                        checked = config.bevel3dEnabled,
                        onCheckedChange = { config = config.copy(bevel3dEnabled = it) }
                    )
                    AnimatedVisibility(visible = config.bevel3dEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            LabeledSliderRow("Яркость", config.bevel3dIntensity, 0.1f..1f) {
                                config = config.copy(bevel3dIntensity = it)
                            }
                            LabeledSliderRow("Толщина", config.bevel3dThickness, 0.15f..1f) {
                                config = config.copy(bevel3dThickness = it)
                            }
                            LabeledSliderRow("Блик", config.bevel3dGloss, 0.0f..1f) {
                                config = config.copy(bevel3dGloss = it)
                            }
                        }
                    }
                }
            }

            // ==========================================================
            // ФОТОГРАФИИ (до 12) + АНИМАЦИЯ ПЕРЕКЛЮЧЕНИЯ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Выбранные изображения", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${config.photos.size}/12", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                if (config.photos.size >= 12) {
                                    Toast.makeText(context, "Максимум 12 изображений", Toast.LENGTH_SHORT).show()
                                } else {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Добавить фото", modifier = Modifier.size(28.dp))
                    }

                    config.photos.forEachIndexed { index, slot ->
                        val isSelected = index == config.activePhotoIndex
                        val thumb = bitmapCache[slot.imagePath]
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)) else Modifier)
                                .clickable { config = config.copy(activePhotoIndex = index) }
                        ) {
                            if (thumb != null) {
                                Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .clickable {
                                            val updated = config.photos.toMutableList().apply { removeAt(index) }
                                            config = config.copy(photos = updated, activePhotoIndex = (index - 1).coerceAtLeast(0))
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Close, "Удалить", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }

                if (config.photos.size > 1) {
                    Text("Анимация смены фото", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TransitionAnim.entries.forEach { anim ->
                            FilterChip(
                                selected = config.transitionAnim == anim,
                                onClick = { config = config.copy(transitionAnim = anim) },
                                label = { Text(anim.label) }
                            )
                        }
                    }
                }
            }

            // ==========================================================
            // ТЕКСТ + LIQUID GLASS ТЕКСТ + ИМПОРТ ШРИФТА (.ttf/.otf)
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = config.text,
                    onValueChange = { if (it.length <= 20) config = config.copy(text = it) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    label = { Text("Текст (${config.text.length}/20)") },
                    trailingIcon = {
                        if (config.text.isNotEmpty()) {
                            IconButton(onClick = { config = config.copy(text = "") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                ToggleRow(
                    title = "Liquid Glass текст",
                    subtitle = "Полупрозрачные стеклянные буквы с бликом",
                    checked = config.liquidGlassTextEnabled,
                    onCheckedChange = { config = config.copy(liquidGlassTextEnabled = it) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Шрифт", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { fontPicker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(config.customFontName ?: "Импорт .ttf/.otf")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetFontStyle.entries.forEach { style ->
                        val selected = config.customFontPath == null && config.fontStyle == style
                        val previewFamily = when (style) {
                            WidgetFontStyle.SERIF -> FontFamily.Serif
                            WidgetFontStyle.CONDENSED -> FontFamily.Monospace
                            else -> FontFamily.SansSerif
                        }
                        val previewWeight = when (style) {
                            WidgetFontStyle.HEAVY_WIDE -> FontWeight.Black
                            WidgetFontStyle.SERIF -> FontWeight.Medium
                            else -> FontWeight.Bold
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier)
                                .clickable { config = config.copy(fontStyle = style, customFontPath = null, customFontName = null) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Aa", fontFamily = previewFamily, fontWeight = previewWeight, fontSize = 20.sp)
                        }
                    }
                }
            }

            // ==========================================================
            // МАКЕТ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Макет текста", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextLayoutPreset.entries.forEach { preset ->
                        val selected = config.layoutPreset == preset
                        val alignment = when (preset) {
                            TextLayoutPreset.TOP_CENTER -> Alignment.TopCenter
                            TextLayoutPreset.BOTTOM_CENTER -> Alignment.BottomCenter
                            TextLayoutPreset.TOP_LEFT -> Alignment.TopStart
                            TextLayoutPreset.TOP_RIGHT -> Alignment.TopEnd
                            TextLayoutPreset.BOTTOM_LEFT -> Alignment.BottomStart
                            TextLayoutPreset.BOTTOM_RIGHT -> Alignment.BottomEnd
                        }
                        val pillWidth = when (preset) {
                            TextLayoutPreset.TOP_CENTER, TextLayoutPreset.BOTTOM_CENTER -> 40.dp
                            else -> 24.dp
                        }
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)) else Modifier)
                                .clickable { config = config.copy(layoutPreset = preset, textVerticalOffset = 0f) }
                                .padding(10.dp),
                            contentAlignment = alignment
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(pillWidth)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                            )
                        }
                    }
                }

                LabeledSliderRow("Размер", config.textSizeFraction, 0.12f..0.38f) {
                    config = config.copy(textSizeFraction = it)
                }
                LabeledSliderRow("Высота", config.textVerticalOffset, -0.22f..0.22f) {
                    config = config.copy(textVerticalOffset = it)
                }
            }

            // ==========================================================
            // ЦВЕТ ТЕКСТА + АВТОПОДБОР ПОД ФОТО
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Цвет текста", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (activeBgBmp != null) {
                        TextButton(onClick = {
                            scope.launch {
                                extractedPalette = withContext(Dispatchers.Default) {
                                    WidgetCompositeRenderer.extractPaletteColors(activeBgBmp, 5)
                                }
                            }
                        }) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Автоподбор")
                        }
                    }
                }

                if (extractedPalette.isNotEmpty()) {
                    ColorCircleRow(
                        colors = extractedPalette,
                        selectedHex = config.baseColorHex,
                        onSelect = {
                            config = config.copy(baseColorHex = it, subjectGlowColorHex = it, colorShade = 0.55f)
                        }
                    )
                }

                ColorCircleRow(colorPresetsRow1, config.baseColorHex) {
                    config = config.copy(baseColorHex = it, colorShade = 0.5f)
                }
                ColorCircleRow(colorPresetsRow2, config.baseColorHex) {
                    config = config.copy(baseColorHex = it, colorShade = 0.5f)
                }

                Box(modifier = Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(Color.Black, Color(config.baseColorHex), Color.White)))
                    )
                    Slider(
                        value = config.colorShade,
                        onValueChange = { config = config.copy(colorShade = it) },
                        valueRange = 0.05f..0.95f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ==========================================================
            // ДЕЙСТВИЕ ПО НАЖАТИЮ (включая запуск любого приложения!)
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Действие по нажатию на виджет", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WidgetTapMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.tapMode == mode,
                            onClick = {
                                if (mode == WidgetTapMode.LAUNCH_APP) {
                                    showAppPicker = true
                                } else {
                                    config = config.copy(tapMode = mode)
                                }
                            },
                            label = {
                                val text = if (mode == WidgetTapMode.LAUNCH_APP && config.launchAppLabel != null) {
                                    "Запуск: ${config.launchAppLabel}"
                                } else mode.label
                                Text(text)
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AppPickerDialog(
    onDismiss: () -> Unit,
    onSelect: (InstalledAppItem) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0)
                .map { info ->
                    InstalledAppItem(
                        label = info.loadLabel(pm).toString(),
                        packageName = info.activityInfo.packageName
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }
    }

    val filtered = remember(apps, search) {
        if (search.isBlank()) apps
        else apps.filter { it.label.contains(search, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выберите приложение") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Поиск...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.height(300.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        TextButton(
                            onClick = { onSelect(app) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = app.label,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(72.dp))
        Slider(value = value, onValueChange = onValueChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ColorCircleRow(
    colors: List<Long>,
    selectedHex: Long,
    onSelect: (Long) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        colors.forEach { hex ->
            val selected = hex == selectedHex
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .then(
                        if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(3.dp)
                        else Modifier.padding(3.dp)
                    )
                    .clip(CircleShape)
                    .background(Color(hex))
                    .border(1.dp, Color.Gray.copy(alpha = 0.25f), CircleShape)
                    .clickable { onSelect(hex) }
            )
        }
    }
}

private fun updateActiveSlot(config: WidgetConfig, transform: (PhotoSlot) -> PhotoSlot): WidgetConfig {
    val idx = config.activePhotoIndex
    if (idx !in config.photos.indices) return config
    val updated = config.photos.toMutableList()
    updated[idx] = transform(updated[idx])
    return config.copy(photos = updated)
}

private fun queryFileName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else null
        }
    }.getOrNull()
}

private fun decodeScaledBitmap(context: android.content.Context, uri: Uri, maxDim: Int): Bitmap? {
    return runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.isMutableRequired = true
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (w > maxDim || h > maxDim) {
                val ratio = min(maxDim.toFloat() / w, maxDim.toFloat() / h)
                decoder.setTargetSize(
                    (w * ratio).toInt().coerceAtLeast(1),
                    (h * ratio).toInt().coerceAtLeast(1)
                )
            }
        }
    }.getOrNull()
}

package com.depthwidget.studio.ui.editor

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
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
import androidx.compose.ui.draw.shadow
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetEditorScreen(
    initialConfig: WidgetConfig,
    repo: WidgetRepository,
    onDone: (WidgetConfig) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val segmenter = remember { SubjectSegmenterHelper(context) }

    var config by remember { mutableStateOf(initialConfig) }
    var isProcessingMl by remember { mutableStateOf(false) }
    var mlStatusText by remember { mutableStateOf<String?>(null) }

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

    // Состояние живого перетягивания уголка превью пальцем (от 1×1 до 4×4)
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

    val targetWidthDp: Dp = if (isResizing) {
        with(density) { liveWidthPx.toDp() }
    } else {
        cellSizeDp * config.gridCols
    }
    val targetHeightDp: Dp = if (isResizing) {
        with(density) { liveHeightPx.toDp() }
    } else {
        cellSizeDp * config.gridRows
    }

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

    val cornerDp = if (config.cornerStyle == CornerStyle.PILL) {
        min(animatedWidthDp.value, animatedHeightDp.value).dp / 2
    } else {
        config.cornerStyle.radiusDp.dp
    }

    // 1-в-1 композитный рендер (включая 3D-стекло и объёмную тень)
    val previewBitmap = remember(
        previewRatio,
        animatedWidthDp,
        cornerDp,
        config,
        activeSlot,
        activeBgBmp,
        activeFgBmp
    ) {
        val (rw, rh) = WidgetCompositeRenderer.computeSafeRenderSize(previewRatio, maxTotalPixels = 220_000)
        val pxPerDp = rw / animatedWidthDp.value.coerceAtLeast(1f)
        val cornerPx = (cornerDp.value * pxPerDp).coerceAtMost(min(rw, rh) / 2f)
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

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Изменить", fontWeight = FontWeight.SemiBold) }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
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
                        Text("Готово", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // ==========================================================
            // СЦЕНА ПРЕДПРОСМОТРА С ПЕРЕТЯГИВАНИЕМ УГОЛКА ПАЛЬЦЕМ (1×1..4×4)
            // ==========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(292.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(cellSizeDp * 4)) {
                    val step = size.width / 4f
                    val dotColor = Color.Gray.copy(alpha = if (isResizing) 0.45f else 0.16f)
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
                    val sizeHint = when {
                        colsNow == 1 && rowsNow == 1 -> "1×1 • Как иконка"
                        colsNow == 2 && rowsNow == 1 -> "2×1 • Как 2 иконки"
                        colsNow == 1 && rowsNow == 2 -> "1×2 • Вертикальный"
                        else -> "${colsNow}×${rowsNow} • Тяни за уголок ↘"
                    }
                    Text(
                        text = sizeHint,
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
                            .shadow(12.dp, RoundedCornerShape(cornerDp))
                            .clip(RoundedCornerShape(cornerDp))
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
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )

                        if (isProcessingMl) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.5f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }
                    }

                    // ТАКТИЛЬНЫЙ УГОЛОК РАСТЯГИВАНИЯ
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
                            drawLine(
                                color = accentColor,
                                start = Offset(size.width * 0.8f, size.height * 0.25f),
                                end = Offset(size.width * 0.8f, size.height * 0.8f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = accentColor,
                                start = Offset(size.width * 0.25f, size.height * 0.8f),
                                end = Offset(size.width * 0.8f, size.height * 0.8f),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }

            // Быстрые кнопки размеров
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val quickSizes = listOf(
                    1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 2, 2 to 3, 4 to 2, 3 to 3, 4 to 4
                )
                quickSizes.forEach { (c, r) ->
                    FilterChip(
                        selected = config.gridCols == c && config.gridRows == r,
                        onClick = { config = config.copy(gridCols = c, gridRows = r) },
                        label = { Text("${c}×${r}") }
                    )
                }
            }

            // ==========================================================
            // ЭФФЕКТ ГЛУБИНЫ + 3D-СТЕКЛО + ОБЪЁМНАЯ ТЕНЬ (вкл/выкл + настройка)
            // ==========================================================
            ElevatedCard(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Эффект глубины
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Применить эффект глубины", style = MaterialTheme.typography.titleMedium)
                            mlStatusText?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Switch(
                            checked = config.depthEffectEnabled,
                            onCheckedChange = { config = config.copy(depthEffectEnabled = it) }
                        )
                    }

                    // Кнопка повторного вырезания, если для фото ещё не готова маска ML Kit
                    if (activeSlot != null && activeBgBmp != null && activeFgBmp == null && !isProcessingMl) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isProcessingMl = true
                                    mlStatusText = "Повторное вырезание (ML Kit)..."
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

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // 2. Объёмная тень от персонажа на текст и фон
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Объёмная тень объекта", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Тень от персонажа на текст и фон",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.subjectShadowEnabled,
                            enabled = config.depthEffectEnabled,
                            onCheckedChange = { config = config.copy(subjectShadowEnabled = it) }
                        )
                    }

                    AnimatedVisibility(visible = config.depthEffectEnabled && config.subjectShadowEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            LabeledSliderRow(
                                label = "Сила",
                                value = config.subjectShadowIntensity,
                                range = 0.1f..1.0f,
                                onValueChange = { config = config.copy(subjectShadowIntensity = it) }
                            )
                            LabeledSliderRow(
                                label = "Мягкость",
                                value = config.subjectShadowBlur,
                                range = 0.1f..1.0f,
                                onValueChange = { config = config.copy(subjectShadowBlur = it) }
                            )
                            LabeledSliderRow(
                                label = "Глубина",
                                value = config.subjectShadowOffset,
                                range = 0.0f..1.0f,
                                onValueChange = { config = config.copy(subjectShadowOffset = it) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // 3. 3D-эффект стеклянной грани (без гироскопа, 0% заряда)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("3D-грань и блик стекла", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Объёмный световой контур по краям",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.bevel3dEnabled,
                            onCheckedChange = { config = config.copy(bevel3dEnabled = it) }
                        )
                    }

                    AnimatedVisibility(visible = config.bevel3dEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            LabeledSliderRow(
                                label = "Яркость",
                                value = config.bevel3dIntensity,
                                range = 0.1f..1.0f,
                                onValueChange = { config = config.copy(bevel3dIntensity = it) }
                            )
                            LabeledSliderRow(
                                label = "Толщина",
                                value = config.bevel3dThickness,
                                range = 0.15f..1.0f,
                                onValueChange = { config = config.copy(bevel3dThickness = it) }
                            )
                            LabeledSliderRow(
                                label = "Блик",
                                value = config.bevel3dGloss,
                                range = 0.0f..1.0f,
                                onValueChange = { config = config.copy(bevel3dGloss = it) }
                            )
                        }
                    }
                }
            }

            // ==========================================================
            // ВЫБРАННЫЕ ИЗОБРАЖЕНИЯ (до 12 штук)
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Выбранные изображения",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${config.photos.size}/12",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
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
                                .then(
                                    if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                                    else Modifier
                                )
                                .clickable { config = config.copy(activePhotoIndex = index) }
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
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
                                            config = config.copy(
                                                photos = updated,
                                                activePhotoIndex = (index - 1).coerceAtLeast(0)
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Удалить", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
            }

            // ==========================================================
            // ТЕКСТ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Текст", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${config.text.length}/20", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                OutlinedTextField(
                    value = config.text,
                    onValueChange = { if (it.length <= 20) config = config.copy(text = it) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    placeholder = { Text("Например, Octavia") },
                    trailingIcon = {
                        if (config.text.isNotEmpty()) {
                            IconButton(onClick = { config = config.copy(text = "") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ==========================================================
            // ШРИФТ (карточки Aa)
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Шрифт", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetFontStyle.entries.forEach { style ->
                        val selected = config.fontStyle == style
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
                                .height(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .then(
                                    if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                    else Modifier
                                )
                                .clickable { config = config.copy(fontStyle = style) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Aa",
                                fontFamily = previewFamily,
                                fontWeight = previewWeight,
                                fontSize = 22.sp
                            )
                        }
                    }
                }
            }

            // ==========================================================
            // МАКЕТ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Макет", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                .size(62.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                .then(
                                    if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                                    else Modifier
                                )
                                .clickable { config = config.copy(layoutPreset = preset, textVerticalOffset = 0f) }
                                .padding(10.dp),
                            contentAlignment = alignment
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(pillWidth)
                                    .height(11.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                            )
                        }
                    }
                }

                LabeledSliderRow(
                    label = "Размер",
                    value = config.textSizeFraction,
                    range = 0.12f..0.38f,
                    onValueChange = { config = config.copy(textSizeFraction = it) }
                )
                LabeledSliderRow(
                    label = "Высота",
                    value = config.textVerticalOffset,
                    range = -0.22f..0.22f,
                    onValueChange = { config = config.copy(textVerticalOffset = it) }
                )
            }

            // ==========================================================
            // ЦВЕТ ТЕКСТА + ГРАДИЕНТНЫЙ ПОЛЗУНОК ОТТЕНКА
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Цвет текста", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

                ColorCircleRow(
                    colors = colorPresetsRow1,
                    selectedHex = config.baseColorHex,
                    onSelect = { config = config.copy(baseColorHex = it, colorShade = 0.5f) }
                )
                ColorCircleRow(
                    colors = colorPresetsRow2,
                    selectedHex = config.baseColorHex,
                    onSelect = { config = config.copy(baseColorHex = it, colorShade = 0.5f) }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Black, Color(config.baseColorHex), Color.White)
                                )
                            )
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
            // СКРУГЛЕНИЕ УГЛОВ
            // ==========================================================
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Скругление углов", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CornerStyle.entries.forEach { corner ->
                        FilterChip(
                            selected = config.cornerStyle == corner,
                            onClick = { config = config.copy(cornerStyle = corner) },
                            label = { Text(corner.label) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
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
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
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
                    .size(40.dp)
                    .then(
                        if (selected) Modifier
                            .border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            .padding(3.dp)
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

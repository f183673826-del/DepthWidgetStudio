package com.depthwidget.studio.ui.editor

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.depthwidget.studio.data.TapActionType
import com.depthwidget.studio.data.WidgetConfig
import com.depthwidget.studio.data.WidgetShape
import com.depthwidget.studio.media.MediaFrameExtractor
import com.depthwidget.studio.ml.SubjectSegmenterHelper
import com.depthwidget.studio.render.WidgetLayerRenderer
import kotlinx.coroutines.launch

data class EditorMediaPayload(
    val dayBitmap: Bitmap?,
    val nightBitmap: Bitmap?,
    val foregroundCutout: Bitmap?,
    val animationFrames: List<Bitmap>,
    val galleryBitmaps: List<Bitmap>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetEditorScreen(
    initialConfig: WidgetConfig,
    onApplyWidget: (WidgetConfig, EditorMediaPayload) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val segmenter = remember { SubjectSegmenterHelper() }

    var config by remember { mutableStateOf(initialConfig) }
    var dayBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var nightBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var foregroundBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var animationFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var galleryBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var isProcessing by remember { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Без доступа к аудио пульсация под музыку не сработает", Toast.LENGTH_SHORT).show()
            config = config.copy(musicPulseEnabled = false)
        }
    }

    // Выбор основного фото / GIF / MP4
    val mainMediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isProcessing = true
                val extracted = MediaFrameExtractor.extract(context, uri)
                if (extracted != null) {
                    dayBitmap = extracted.primaryBitmap
                    animationFrames = extracted.animationFrames
                    if (galleryBitmaps.isEmpty()) galleryBitmaps = listOf(extracted.primaryBitmap)
                    foregroundBitmap = runCatching {
                        segmenter.extractForeground(extracted.primaryBitmap)
                    }.getOrNull()
                }
                isProcessing = false
            }
        }
    }

    // Выбор ночного фона
    val nightMediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val extracted = MediaFrameExtractor.extract(context, uri)
                if (extracted != null) nightBitmap = extracted.primaryBitmap
            }
        }
    }

    // Выбор нескольких фото для переключения по тапу
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val list = uris.mapNotNull { MediaFrameExtractor.extract(context, it)?.primaryBitmap }
                if (list.isNotEmpty()) {
                    galleryBitmaps = list
                    Toast.makeText(context, "Добавлено фото для переключения: ${list.size}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val colorPresets = listOf(
        0xFFD9A7FFL, 0xFF9C4DFFL, 0xFF00E5FFL,
        0xFFFF4081L, 0xFF69F0AEL, 0xFFFFD740L, 0xFFFFFFFFL
    )

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Depth Widget Studio", fontWeight = FontWeight.SemiBold) },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            onApplyWidget(
                                config,
                                EditorMediaPayload(
                                    dayBitmap = dayBitmap,
                                    nightBitmap = nightBitmap,
                                    foregroundCutout = foregroundBitmap,
                                    animationFrames = animationFrames,
                                    galleryBitmaps = galleryBitmaps
                                )
                            )
                        },
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("На экран")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(10.dp))

            // ЖИВОЕ ПРЕВЬЮ ВИДЖЕТА (3 СЛОЯ + ЭФФЕКТЫ)
            val previewBg = remember(dayBitmap, config.shape, config.cornerRadiusDp, config.glassmorphismEnabled) {
                WidgetLayerRenderer.renderBackgroundLayer(dayBitmap, 420, 420, config)
            }
            val previewFg = remember(foregroundBitmap, config.shape, config.cornerRadiusDp, config.stickerOutlineEnabled) {
                foregroundBitmap?.let { WidgetLayerRenderer.renderForegroundLayer(it, 420, 420, config) }
            }
            val previewBorder = remember(config.shape, config.cornerRadiusDp, config.borderWidthDp, config.borderColorHex, config.neonGlowRadius) {
                WidgetLayerRenderer.renderBorderWithNeon(420, 420, config, 1f)
            }

            Box(
                modifier = Modifier
                    .size(240.dp)
                    .shadow(
                        elevation = if (config.neonGlowRadius > 2f) 18.dp else 6.dp,
                        shape = RoundedCornerShape(config.cornerRadiusDp.dp),
                        ambientColor = Color(config.borderColorHex),
                        spotColor = Color(config.borderColorHex)
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Слой 1: Фон
                Image(
                    bitmap = previewBg.asImageBitmap(),
                    contentDescription = "Preview Background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Слой 2: Текст или часы ЗА объектом
                Text(
                    text = if (config.useClockInsteadOfText) "19:42" else config.titleText,
                    color = Color(config.textColorHex),
                    fontSize = config.textSizeSp.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = config.textTopOffsetDp.dp)
                )

                // Слой 3: Вырезанный персонаж (ML Kit Depth Effect)
                if (config.depthEffectEnabled && previewFg != null) {
                    Image(
                        bitmap = previewFg.asImageBitmap(),
                        contentDescription = "Preview Foreground",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Слой 4: Неоновая рамка
                Image(
                    bitmap = previewBorder.asImageBitmap(),
                    contentDescription = "Preview Border",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )

                if (isProcessing) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(8.dp))
                            Text("ML Kit вырезает объект...", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Кнопки выбора медиа
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        mainMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Фото / GIF / MP4")
                }

                FilledTonalButton(
                    onClick = {
                        nightMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    Icon(Icons.Rounded.DarkMode, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ночь")
                }
            }

            if (animationFrames.size > 1) {
                Spacer(Modifier.height(6.dp))
                AssistChip(
                    onClick = {},
                    label = { Text("Анимация активна: извлечено ${animationFrames.size} кадров") },
                    leadingIcon = { Icon(Icons.Rounded.Movie, contentDescription = null) }
                )
            }

            Spacer(Modifier.height(14.dp))

            // БЛОК 1: ТЕКСТ И ГЛУБИНА
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Текст и Depth Effect", style = MaterialTheme.typography.titleMedium)

                    EditorSwitchRow(
                        title = "Эффект глубины (ML Kit)",
                        checked = config.depthEffectEnabled,
                        onCheckedChange = { config = config.copy(depthEffectEnabled = it) }
                    )

                    EditorSwitchRow(
                        title = "Показывать часы вместо текста",
                        checked = config.useClockInsteadOfText,
                        onCheckedChange = { config = config.copy(useClockInsteadOfText = it) }
                    )

                    if (!config.useClockInsteadOfText) {
                        OutlinedTextField(
                            value = config.titleText,
                            onValueChange = { config = config.copy(titleText = it) },
                            label = { Text("Надпись за объектом") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text("Размер текста: ${config.textSizeSp.toInt()} sp", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = config.textSizeSp,
                        onValueChange = { config = config.copy(textSizeSp = it) },
                        valueRange = 20f..72f
                    )

                    Text("Отступ сверху: ${config.textTopOffsetDp.toInt()} dp", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = config.textTopOffsetDp,
                        onValueChange = { config = config.copy(textTopOffsetDp = it) },
                        valueRange = 0f..110f
                    )

                    Text("Цвет текста", style = MaterialTheme.typography.labelLarge)
                    ColorPickerRow(
                        colors = colorPresets,
                        selectedHex = config.textColorHex,
                        onSelect = { config = config.copy(textColorHex = it) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // БЛОК 2: ФОРМА, НЕОН, СТИКЕР И СТЕКЛО
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Форма и стиль", style = MaterialTheme.typography.titleMedium)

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
                                label = { Text(shape.displayName) }
                            )
                        }
                    }

                    if (config.shape == WidgetShape.ROUNDED_SQUARE) {
                        Text("Скругление углов: ${config.cornerRadiusDp.toInt()} dp", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = config.cornerRadiusDp,
                            onValueChange = { config = config.copy(cornerRadiusDp = it) },
                            valueRange = 0f..64f
                        )
                    }

                    Text("Толщина обводки: ${config.borderWidthDp.toInt()} dp", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = config.borderWidthDp,
                        onValueChange = { config = config.copy(borderWidthDp = it) },
                        valueRange = 0f..10f
                    )

                    Text("Неоновое свечение: ${config.neonGlowRadius.toInt()}", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = config.neonGlowRadius,
                        onValueChange = { config = config.copy(neonGlowRadius = it) },
                        valueRange = 0f..32f
                    )

                    Text("Цвет обводки и неона", style = MaterialTheme.typography.labelLarge)
                    ColorPickerRow(
                        colors = colorPresets,
                        selectedHex = config.borderColorHex,
                        onSelect = { config = config.copy(borderColorHex = it) }
                    )

                    EditorSwitchRow(
                        title = "Матовое стекло (Glassmorphism)",
                        checked = config.glassmorphismEnabled,
                        onCheckedChange = { config = config.copy(glassmorphismEnabled = it) }
                    )

                    EditorSwitchRow(
                        title = "Обводка персонажа в стиле стикера",
                        checked = config.stickerOutlineEnabled,
                        onCheckedChange = { config = config.copy(stickerOutlineEnabled = it) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // БЛОК 3: 3D И УМНЫЕ ФУНКЦИИ
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("3D и умные функции", style = MaterialTheme.typography.titleMedium)

                    EditorSwitchRow(
                        title = "3D-параллакс по гироскопу",
                        checked = config.parallaxEnabled,
                        onCheckedChange = { config = config.copy(parallaxEnabled = it) }
                    )

                    EditorSwitchRow(
                        title = "Пульсация обводки под музыку",
                        checked = config.musicPulseEnabled,
                        onCheckedChange = { enabled ->
                            config = config.copy(musicPulseEnabled = enabled)
                            if (enabled) audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    )

                    EditorSwitchRow(
                        title = "Автосмена темы (День / Ночь)",
                        checked = config.autoDayNightSwitch,
                        onCheckedChange = { config = config.copy(autoDayNightSwitch = it) }
                    )

                    HorizontalDivider()
                    Text("Действия при нажатии (левая / правая зона)", style = MaterialTheme.typography.labelLarge)

                    TapActionSelector(
                        label = "Левая часть:",
                        selected = config.leftTapAction,
                        onSelect = { config = config.copy(leftTapAction = it) }
                    )
                    TapActionSelector(
                        label = "Правая часть:",
                        selected = config.rightTapAction,
                        onSelect = { config = config.copy(rightTapAction = it) }
                    )

                    OutlinedButton(
                        onClick = {
                            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Collections, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Выбрать фото для переключения (${galleryBitmaps.size})")
                    }

                    OutlinedTextField(
                        value = config.targetPackageName,
                        onValueChange = { config = config.copy(targetPackageName = it) },
                        label = { Text("Пакет приложения (например com.spotify.music)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(36.dp))
        }
    }
}

@Composable
private fun EditorSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ColorPickerRow(
    colors: List<Long>,
    selectedHex: Long,
    onSelect: (Long) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { hex ->
            val isSelected = hex == selectedHex
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(hex))
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Gray,
                        shape = CircleShape
                    )
                    .clickable { onSelect(hex) }
            )
        }
    }
}

@Composable
private fun TapActionSelector(
    label: String,
    selected: TapActionType,
    onSelect: (TapActionType) -> Unit
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TapActionType.entries.forEach { action ->
                FilterChip(
                    selected = selected == action,
                    onClick = { onSelect(action) },
                    label = { Text(action.displayName) }
                )
            }
        }
    }
}

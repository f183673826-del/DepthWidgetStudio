package com.depthwidget.studio.data

import kotlinx.serialization.Serializable

enum class WidgetShape(val displayName: String) {
    ROUNDED_SQUARE("Квадрат"),
    CIRCLE("Круг"),
    SQUIRCLE("Сквиркл"),
    ARCH("Арка"),
    HEXAGON("Гексагон")
}

enum class TapActionType(val displayName: String) {
    NONE("Ничего"),
    NEXT_IMAGE("Сменить фото"),
    OPEN_APP("Открыть приложение"),
    TOGGLE_MUSIC("Пауза / Плей музыки")
}

@Serializable
data class WidgetConfig(
    val widgetId: Int = -1,
    val titleText: String = "Octavia",
    val useClockInsteadOfText: Boolean = false,
    val textColorHex: Long = 0xFFD9A7FF,
    val textSizeSp: Float = 42f,
    val textTopOffsetDp: Float = 16f,

    // Форма, обводка, эффекты
    val shape: WidgetShape = WidgetShape.ROUNDED_SQUARE,
    val cornerRadiusDp: Float = 28f,
    val borderWidthDp: Float = 3f,
    val borderColorHex: Long = 0xFF9C4DFF,
    val neonGlowRadius: Float = 16f,
    val glassmorphismEnabled: Boolean = false,
    val stickerOutlineEnabled: Boolean = false,
    val stickerOutlineColorHex: Long = 0xFFFFFFFF,

    // Умные функции
    val depthEffectEnabled: Boolean = true,
    val parallaxEnabled: Boolean = false,
    val musicPulseEnabled: Boolean = false,
    val autoDayNightSwitch: Boolean = true,

    // Медиа (пути во внутреннем хранилище приложения)
    val dayImagePath: String? = null,
    val nightImagePath: String? = null,
    val foregroundCutoutPath: String? = null,
    val animationFramePaths: List<String> = emptyList(),
    val galleryImagePaths: List<String> = emptyList(),
    val currentGalleryIndex: Int = 0,

    // Зоны нажатия
    val leftTapAction: TapActionType = TapActionType.NEXT_IMAGE,
    val rightTapAction: TapActionType = TapActionType.OPEN_APP,
    val targetPackageName: String = "com.spotify.music"
)

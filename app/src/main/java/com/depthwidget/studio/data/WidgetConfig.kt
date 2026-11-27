package com.depthwidget.studio.data

import kotlinx.serialization.Serializable

enum class WidgetFontStyle(val label: String) {
    SANS_BOLD("Обычный"),
    HEAVY_WIDE("Жирный"),
    SERIF("Антиква"),
    CONDENSED("Узкий")
}

enum class TextLayoutPreset(val label: String) {
    TOP_CENTER("Сверху"),
    BOTTOM_CENTER("Снизу"),
    TOP_LEFT("Верх-лево"),
    TOP_RIGHT("Верх-право"),
    BOTTOM_LEFT("Низ-лево"),
    BOTTOM_RIGHT("Низ-право")
}

enum class CornerStyle(val label: String, val radiusDp: Int) {
    SOFT("Мягкий", 14),
    STANDARD("Стандарт", 22),
    ROUNDED("Сильный", 32),
    PILL("Круг", 99)
}

enum class WidgetTapMode(val label: String) {
    NEXT_PHOTO_OR_EDIT("Сменить фото / Редактор"),
    OPEN_EDITOR("Открыть редактор"),
    NONE("Ничего")
}

@Serializable
data class PhotoSlot(
    val id: String,
    val imagePath: String,
    val cutoutPath: String? = null,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val zoom: Float = 1f
)

@Serializable
data class WidgetConfig(
    val widgetId: Int = -1,
    val depthEffectEnabled: Boolean = true,

    // 3D-эффект стеклянной грани и объёмного блика (вкл/выкл + настройка)
    val bevel3dEnabled: Boolean = true,
    val bevel3dIntensity: Float = 0.65f,   // Яркость блика и 3D-грани (0.1..1.0)
    val bevel3dThickness: Float = 0.50f,   // Толщина фаски по краю (0.15..1.0)
    val bevel3dGloss: Float = 0.35f,       // Лёгкий объёмный блик стекла по поверхности (0.0..1.0)

    // Объёмная тень от вырезанного персонажа на текст и фон (вкл/выкл + настройка)
    val subjectShadowEnabled: Boolean = true,
    val subjectShadowIntensity: Float = 0.65f, // Насыщенность тени (0.1..1.0)
    val subjectShadowBlur: Float = 0.50f,      // Мягкость / размытие (0.1..1.0)
    val subjectShadowOffset: Float = 0.45f,    // Смещение / глубина отрыва (0.0..1.0)

    // Сетка превью (от 1x1 до 4x4)
    val gridCols: Int = 2,
    val gridRows: Int = 2,

    // Фотографии (до 12 штук)
    val photos: List<PhotoSlot> = emptyList(),
    val activePhotoIndex: Int = 0,

    // Текст, шрифт, макет, цвет + яркость
    val text: String = "Octavia",
    val fontStyle: WidgetFontStyle = WidgetFontStyle.HEAVY_WIDE,
    val layoutPreset: TextLayoutPreset = TextLayoutPreset.TOP_CENTER,
    val textSizeFraction: Float = 0.22f,
    val textVerticalOffset: Float = 0.0f,
    val baseColorHex: Long = 0xFFD9A7FF,
    val colorShade: Float = 0.55f,

    // Форма и взаимодействие
    val cornerStyle: CornerStyle = CornerStyle.STANDARD,
    val tapMode: WidgetTapMode = WidgetTapMode.NEXT_PHOTO_OR_EDIT
) {
    val activePhoto: PhotoSlot?
        get() = photos.getOrNull(activePhotoIndex) ?: photos.firstOrNull()
}

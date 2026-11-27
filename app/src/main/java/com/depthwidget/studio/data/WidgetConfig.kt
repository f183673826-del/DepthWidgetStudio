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

enum class WidgetShape(val label: String) {
    RECTANGLE("Полный"),
    SQUARE_1_1("Квадрат 1:1"),
    SQUIRCLE("Иконка"),
    CIRCLE("Круг"),
    CAPSULE("Капсула"),
    HEART("Сердце"),
    STAR("Звезда")
}

enum class CornerStyle(val label: String, val radiusDp: Int) {
    SOFT("Мягкий", 14),
    STANDARD("Стандарт", 24),
    ROUNDED("Сильный", 36)
}

enum class TransitionAnim(val label: String) {
    NONE("Без анимации"),
    FADE("Растворение"),
    SLIDE_HORIZONTAL("Листание"),
    SLIDE_VERTICAL("Сдвиг вверх")
}

enum class WidgetTapMode(val label: String) {
    NEXT_PHOTO_OR_EDIT("Сменить фото / Редактор"),
    LAUNCH_APP("Запустить приложение"),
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

    // Liquid Glass фон (полупрозрачное стекло вместо фона фото)
    val liquidGlassBgEnabled: Boolean = false,
    val liquidGlassBgOpacity: Float = 0.28f,
    val liquidGlassTintHex: Long = 0xFFFFFFFF,

    // Liquid Glass текст (стеклянные буквы с бликом и контуром)
    val liquidGlassTextEnabled: Boolean = false,

    // Контровой свет / свечение (Glow) за вырезанным персонажем
    val subjectGlowEnabled: Boolean = false,
    val subjectGlowColorHex: Long = 0xFFD9A7FF,
    val subjectGlowIntensity: Float = 0.65f,
    val subjectGlowRadius: Float = 0.50f,

    // 3D-грань и блик стекла
    val bevel3dEnabled: Boolean = true,
    val bevel3dIntensity: Float = 0.65f,
    val bevel3dThickness: Float = 0.50f,
    val bevel3dGloss: Float = 0.35f,

    // Объёмная тень объекта
    val subjectShadowEnabled: Boolean = true,
    val subjectShadowIntensity: Float = 0.65f,
    val subjectShadowBlur: Float = 0.50f,
    val subjectShadowOffset: Float = 0.45f,

    // Форма и углы
    val shape: WidgetShape = WidgetShape.RECTANGLE,
    val cornerStyle: CornerStyle = CornerStyle.STANDARD,

    // Анимация переключения фото
    val transitionAnim: TransitionAnim = TransitionAnim.FADE,
    val flipperSlot: Int = 0,

    // Сетка превью (от 1x1 до 4x4)
    val gridCols: Int = 2,
    val gridRows: Int = 2,

    // Фотографии (до 12 штук)
    val photos: List<PhotoSlot> = emptyList(),
    val activePhotoIndex: Int = 0,

    // Текст, шрифт (+ импорт .ttf/.otf), макет, цвет + оттенок
    val text: String = "Octavia",
    val fontStyle: WidgetFontStyle = WidgetFontStyle.HEAVY_WIDE,
    val customFontPath: String? = null,
    val customFontName: String? = null,
    val layoutPreset: TextLayoutPreset = TextLayoutPreset.TOP_CENTER,
    val textSizeFraction: Float = 0.22f,
    val textVerticalOffset: Float = 0.0f,
    val baseColorHex: Long = 0xFFD9A7FF,
    val colorShade: Float = 0.55f,

    // Действие по нажатию (+ запуск любого приложения)
    val tapMode: WidgetTapMode = WidgetTapMode.NEXT_PHOTO_OR_EDIT,
    val launchPackageName: String? = null,
    val launchAppLabel: String? = null
) {
    val activePhoto: PhotoSlot?
        get() = photos.getOrNull(activePhotoIndex) ?: photos.firstOrNull()
}

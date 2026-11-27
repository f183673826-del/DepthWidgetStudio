package com.depthwidget.studio.ml

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SubjectSegmenterHelper {

    private val options = SubjectSegmenterOptions.Builder()
        .enableForegroundBitmap()
        .build()

    private val segmenter = SubjectSegmentation.getClient(options)

    /**
     * Вырезает главный объект/персонажа с картинки локально на устройстве.
     * Возвращает Bitmap с прозрачным фоном для 3-го слоя Depth Effect.
     */
    suspend fun extractForeground(source: Bitmap): Bitmap? =
        suspendCancellableCoroutine { continuation ->
            val inputImage = InputImage.fromBitmap(source, 0)
            segmenter.process(inputImage)
                .addOnSuccessListener { result ->
                    continuation.resume(result.foregroundBitmap)
                }
                .addOnFailureListener { exception ->
                    continuation.resumeWithException(exception)
                }
        }
}

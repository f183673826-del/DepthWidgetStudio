package com.depthwidget.studio.ml

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class SegmentationResult(
    val foreground: Bitmap?,
    val errorMessage: String? = null
)

class SubjectSegmenterHelper(private val context: Context) {

    private val options = SubjectSegmenterOptions.Builder()
        .enableForegroundBitmap()
        .build()

    private val segmenter = SubjectSegmentation.getClient(options)

    suspend fun extractForeground(source: Bitmap): SegmentationResult {
        ensureModuleInstalled()
        return suspendCancellableCoroutine { continuation ->
            val inputImage = InputImage.fromBitmap(source, 0)
            segmenter.process(inputImage)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        continuation.resume(SegmentationResult(result.foregroundBitmap, null))
                    }
                }
                .addOnFailureListener { e ->
                    if (continuation.isActive) {
                        continuation.resume(
                            SegmentationResult(
                                foreground = null,
                                errorMessage = e.localizedMessage ?: "Не удалось вырезать объект"
                            )
                        )
                    }
                }
        }
    }

    private suspend fun ensureModuleInstalled() = suspendCancellableCoroutine<Unit> { cont ->
        val client = ModuleInstall.getClient(context)
        val request = ModuleInstallRequest.newBuilder()
            .addApi(segmenter)
            .build()
        client.installModules(request)
            .addOnCompleteListener {
                if (cont.isActive) cont.resume(Unit)
            }
    }
}

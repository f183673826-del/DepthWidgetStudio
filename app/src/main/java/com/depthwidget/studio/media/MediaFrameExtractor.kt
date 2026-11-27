package com.depthwidget.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

data class ExtractedMedia(
    val primaryBitmap: Bitmap,
    val animationFrames: List<Bitmap> = emptyList()
)

object MediaFrameExtractor {

    private const val MAX_WIDGET_DIM = 512
    private const val MAX_FRAMES = 10

    suspend fun extract(context: Context, uri: Uri): ExtractedMedia? = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        when {
            mime.startsWith("video/") -> extractVideoFrames(context, uri)
            mime.contains("gif") -> extractGifFrames(context, uri)
            else -> extractStaticImage(context, uri)
        }
    }

    private fun extractStaticImage(context: Context, uri: Uri): ExtractedMedia? {
        return runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.isMutableRequired = true
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = scaleDimensions(info.size.width, info.size.height, MAX_WIDGET_DIM)
                decoder.setTargetSize(w, h)
            }
            ExtractedMedia(primaryBitmap = decoded)
        }.getOrNull()
    }

    private fun extractVideoFrames(context: Context, uri: Uri): ExtractedMedia? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 2000L
            val clipDurationUs = min(durationMs, 4000L) * 1000L
            val stepUs = (clipDurationUs / MAX_FRAMES).coerceAtLeast(100_000L)

            val frames = mutableListOf<Bitmap>()
            var timeUs = 0L
            while (frames.size < MAX_FRAMES && timeUs <= clipDurationUs) {
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    frames.add(downscale(frame, MAX_WIDGET_DIM))
                }
                timeUs += stepUs
            }
            if (frames.isEmpty()) null else ExtractedMedia(frames.first(), frames)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractGifFrames(context: Context, uri: Uri): ExtractedMedia? {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return extractStaticImage(context, uri)
            val movie = Movie.decodeByteArray(bytes, 0, bytes.size)
                ?: return extractStaticImage(context, uri)

            val duration = movie.duration().takeIf { it > 0 } ?: 1000
            val w = movie.width().coerceAtLeast(1)
            val h = movie.height().coerceAtLeast(1)
            val (tw, th) = scaleDimensions(w, h, MAX_WIDGET_DIM)

            val frames = mutableListOf<Bitmap>()
            val step = (duration / MAX_FRAMES).coerceAtLeast(50)
            for (i in 0 until MAX_FRAMES) {
                movie.setTime((i * step) % duration)
                val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.scale(tw.toFloat() / w, th.toFloat() / h)
                movie.draw(canvas, 0f, 0f)
                frames.add(bmp)
            }
            ExtractedMedia(frames.first(), frames)
        } catch (_: Exception) {
            extractStaticImage(context, uri)
        }
    }

    fun downscale(bitmap: Bitmap, maxDim: Int): Bitmap {
        val (w, h) = scaleDimensions(bitmap.width, bitmap.height, maxDim)
        return if (w == bitmap.width && h == bitmap.height) {
            bitmap.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        }
    }

    private fun scaleDimensions(w: Int, h: Int, maxDim: Int): Pair<Int, Int> {
        if (w <= maxDim && h <= maxDim) return w to h
        val ratio = min(maxDim.toFloat() / w, maxDim.toFloat() / h)
        return (w * ratio).toInt().coerceAtLeast(1) to (h * ratio).toInt().coerceAtLeast(1)
    }
}

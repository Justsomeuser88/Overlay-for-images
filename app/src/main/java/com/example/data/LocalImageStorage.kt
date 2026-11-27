package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class LocalImageStorage(private val context: Context) {

    companion object {
        private const val IMAGE_DIR_NAME = "overlay_images"
        private const val IMAGE_PREFIX = "veilcast_overlay_"
        private const val LEGACY_IMAGE_FILE_NAME = "veilcast_overlay_image.png"
        private const val MAX_STORED_DIMENSION = 1440
    }

    private fun imageDirectory(): File {
        val dir = File(context.filesDir, IMAGE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    suspend fun importImageFromUri(uri: Uri): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val decoded = decodeBitmapReliably(uri)
                    ?: error("Could not read the selected image. Try picking another image or choosing it via Files.")

                val scaled = scaleDownIfNeeded(decoded, MAX_STORED_DIMENSION)
                if (scaled !== decoded) {
                    decoded.recycle()
                }

                val timestamp = System.currentTimeMillis()
                val outputFile = File(imageDirectory(), "${IMAGE_PREFIX}${timestamp}.png")

                FileOutputStream(outputFile).use { fos ->
                    val ok = scaled.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    fos.flush()
                    if (!ok) {
                        error("Failed to save image locally on device.")
                    }
                }
                scaled.recycle()

                if (!outputFile.exists() || outputFile.length() == 0L) {
                    error("Saved image file is empty. Please try selecting the image again.")
                }

                cleanupOldImages(keepFileName = outputFile.name)

                outputFile.absolutePath to timestamp
            }
        }

    suspend fun deleteStoredImage() = withContext(Dispatchers.IO) {
        val legacy = File(context.filesDir, LEGACY_IMAGE_FILE_NAME)
        if (legacy.exists()) {
            legacy.delete()
        }
        imageDirectory().listFiles()?.forEach { file ->
            if (file.isFile) {
                file.delete()
            }
        }
    }

    fun loadBitmapForOverlay(filePath: String, maxDimensionPx: Int): Bitmap? {
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimensionPx * 2 ||
            bounds.outHeight / sampleSize > maxDimensionPx * 2
        ) {
            sampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun decodeBitmapReliably(uri: Uri): Bitmap? {
        // Strategy 1: API 28+ ImageDecoder directly on ContentResolver (handles HEIC, WebP, EXIF rotation in 1 pass)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val direct = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                decodeWithImageDecoder(source)
            }.getOrNull()
            if (direct != null) return direct
        }

        // Strategy 2: Copy URI stream ONCE into a local seekable temp file (avoids one-shot provider stream failures)
        val rawTempFile = File(context.cacheDir, "import_raw_${System.nanoTime()}.tmp")
        try {
            val copied = copyUriToFileOnce(uri, rawTempFile)
            if (!copied || !rawTempFile.exists() || rawTempFile.length() == 0L) {
                return null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val fromTempDecoder = runCatching {
                    val source = ImageDecoder.createSource(rawTempFile)
                    decodeWithImageDecoder(source)
                }.getOrNull()
                if (fromTempDecoder != null) return fromTempDecoder
            }

            return decodeFileWithBitmapFactory(rawTempFile)
        } finally {
            if (rawTempFile.exists()) {
                rawTempFile.delete()
            }
        }
    }

    private fun decodeWithImageDecoder(source: ImageDecoder.Source): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // Software allocator is mandatory so Bitmap.compress() and Canvas never throw on hardware bitmaps
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false

            val width = info.size.width
            val height = info.size.height
            val maxSide = max(width, height)
            if (maxSide > MAX_STORED_DIMENSION && width > 0 && height > 0) {
                val ratio = MAX_STORED_DIMENSION.toFloat() / maxSide.toFloat()
                val targetW = (width * ratio).roundToInt().coerceAtLeast(1)
                val targetH = (height * ratio).roundToInt().coerceAtLeast(1)
                decoder.setTargetSize(targetW, targetH)
            }
        }
    }

    private fun copyUriToFileOnce(uri: Uri, destination: File): Boolean {
        val resolver = context.contentResolver
        val copiedFromInputStream = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (copiedFromInputStream && destination.length() > 0L) {
            return true
        }

        // Fallback via AssetFileDescriptor for providers that don't expose openInputStream cleanly
        return runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.createInputStream().use { input ->
                    FileOutputStream(destination).use { output ->
                        input.copyTo(output)
                        output.flush()
                    }
                }
                destination.length() > 0L
            } ?: false
        }.getOrDefault(false)
    }

    private fun decodeFileWithBitmapFactory(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val srcWidth = bounds.outWidth
        val srcHeight = bounds.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) return null

        var sampleSize = 1
        while (srcWidth / sampleSize > MAX_STORED_DIMENSION * 2 ||
            srcHeight / sampleSize > MAX_STORED_DIMENSION * 2
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
    }

    private fun cleanupOldImages(keepFileName: String) {
        val legacy = File(context.filesDir, LEGACY_IMAGE_FILE_NAME)
        if (legacy.exists()) {
            legacy.delete()
        }
        imageDirectory().listFiles()?.forEach { file ->
            if (file.isFile && file.name != keepFileName) {
                file.delete()
            }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val newWidth = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newHeight = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}

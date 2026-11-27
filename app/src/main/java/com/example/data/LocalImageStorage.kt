package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class LocalImageStorage(private val context: Context) {

    companion object {
        private const val IMAGE_FILE_NAME = "veilcast_overlay_image.png"
        private const val MAX_STORED_DIMENSION = 1440
    }

    private fun targetFile(): File = File(context.filesDir, IMAGE_FILE_NAME)

    suspend fun importImageFromUri(uri: Uri): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val boundsOptions = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOptions)
                } ?: error("Unable to open selected image.")

                val srcWidth = boundsOptions.outWidth
                val srcHeight = boundsOptions.outHeight
                if (srcWidth <= 0 || srcHeight <= 0) {
                    error("Selected file is not a valid image.")
                }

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

                val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                } ?: error("Failed to decode selected image.")

                val scaled = scaleDownIfNeeded(decoded, MAX_STORED_DIMENSION)
                if (scaled !== decoded) {
                    decoded.recycle()
                }

                val outputFile = targetFile()
                val tempFile = File(context.filesDir, "${IMAGE_FILE_NAME}.tmp")
                FileOutputStream(tempFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    fos.flush()
                }
                scaled.recycle()

                if (outputFile.exists()) {
                    outputFile.delete()
                }
                if (!tempFile.renameTo(outputFile)) {
                    tempFile.copyTo(outputFile, overwrite = true)
                    tempFile.delete()
                }

                outputFile.absolutePath to System.currentTimeMillis()
            }
        }

    suspend fun deleteStoredImage() = withContext(Dispatchers.IO) {
        val file = targetFile()
        if (file.exists()) {
            file.delete()
        }
    }

    fun loadBitmapForOverlay(filePath: String, maxDimensionPx: Int): Bitmap? {
        val file = File(filePath)
        if (!file.exists()) return null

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

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val newWidth = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newHeight = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}

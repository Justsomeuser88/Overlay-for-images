package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.example.data.LocalImageStorage
import com.example.data.OverlayPosition
import com.example.data.OverlaySettings
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayWindowManager(
    private val context: Context,
    private val imageStorage: LocalImageStorage
) {
    private val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootContainer: FrameLayout? = null
    private var imageView: ImageView? = null
    private var badgeView: TextView? = null
    private var currentParams: WindowManager.LayoutParams? = null

    private var loadedImagePath: String? = null
    private var loadedImageTimestamp: Long = 0L
    private var loadedBitmap: Bitmap? = null

    val isShowing: Boolean
        get() = rootContainer != null

    fun showOrUpdate(
        settings: OverlaySettings,
        badgeText: String? = null,
        overrideImagePath: String? = null,
        overrideUpdatedAt: Long = 0L
    ): Boolean {
        if (!PermissionHelper.canDrawOverlays(context)) {
            hide()
            return false
        }
        val imagePath = overrideImagePath ?: settings.imageFilePath ?: run {
            hide()
            return false
        }
        val updatedAt = if (overrideImagePath != null) overrideUpdatedAt else settings.imageUpdatedAt

        val screenSize = getScreenDimensions()
        val bitmap = ensureBitmapLoaded(
            path = imagePath,
            updatedAt = updatedAt,
            maxPx = min(screenSize.first, screenSize.second).coerceAtLeast(720)
        ) ?: run {
            hide()
            return false
        }

        val windowParams = buildLayoutParams(settings, bitmap, screenSize.first, screenSize.second)
        val cornerPx = dpToPx(settings.cornerRadiusDp.toFloat())

        if (rootContainer == null) {
            val container = FrameLayout(context).apply {
                clipToOutline = true
                outlineProvider = roundedOutlineProvider(cornerPx)
                elevation = dpToPx(12f)
                alpha = settings.imageOpacity
            }

            val img = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bitmap)
            }
            container.addView(img)

            val badge = createBadgeView().apply {
                if (badgeText.isNullOrBlank()) {
                    visibility = View.GONE
                } else {
                    text = badgeText
                    visibility = View.VISIBLE
                }
            }
            container.addView(badge)

            return runCatching {
                windowManager.addView(container, windowParams)
                rootContainer = container
                imageView = img
                badgeView = badge
                currentParams = windowParams
                true
            }.getOrElse {
                rootContainer = null
                imageView = null
                badgeView = null
                currentParams = null
                false
            }
        } else {
            val container = rootContainer ?: return false
            container.alpha = settings.imageOpacity
            container.outlineProvider = roundedOutlineProvider(cornerPx)
            container.invalidateOutline()
            imageView?.setImageBitmap(bitmap)
            updateBadgeText(badgeText)

            return runCatching {
                windowManager.updateViewLayout(container, windowParams)
                currentParams = windowParams
                true
            }.getOrElse {
                hide()
                false
            }
        }
    }

    fun updateBadgeText(badgeText: String?) {
        val badge = badgeView ?: return
        if (badgeText.isNullOrBlank()) {
            badge.visibility = View.GONE
        } else {
            badge.text = badgeText
            badge.visibility = View.VISIBLE
        }
    }

    fun hide() {
        val container = rootContainer ?: return
        runCatching {
            windowManager.removeViewImmediate(container)
        }.onFailure {
            runCatching { windowManager.removeView(container) }
        }
        rootContainer = null
        imageView = null
        badgeView = null
        currentParams = null
    }

    fun release() {
        hide()
        loadedBitmap?.recycle()
        loadedBitmap = null
        loadedImagePath = null
        loadedImageTimestamp = 0L
    }

    private fun ensureBitmapLoaded(path: String, updatedAt: Long, maxPx: Int): Bitmap? {
        val existing = loadedBitmap
        if (existing != null && !existing.isRecycled &&
            loadedImagePath == path && loadedImageTimestamp == updatedAt
        ) {
            return existing
        }
        loadedBitmap?.recycle()
        val freshlyLoaded = imageStorage.loadBitmapForOverlay(path, maxPx)
        loadedBitmap = freshlyLoaded
        loadedImagePath = path
        loadedImageTimestamp = updatedAt
        return freshlyLoaded
    }

    private fun buildLayoutParams(
        settings: OverlaySettings,
        bitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int
    ): WindowManager.LayoutParams {
        val targetWidth = (screenWidth * settings.imageSizeFraction)
            .roundToInt()
            .coerceIn(dpToPx(96f).roundToInt(), (screenWidth * 0.96f).roundToInt())

        val aspectRatio = if (bitmap.width > 0) {
            bitmap.height.toFloat() / bitmap.width.toFloat()
        } else {
            1f
        }
        val maxAllowedHeight = (screenHeight * 0.68f).roundToInt()
        val targetHeight = (targetWidth * aspectRatio)
            .roundToInt()
            .coerceIn(dpToPx(72f).roundToInt(), maxAllowedHeight)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // Non-focusable and non-touchable so emergency controls, navigation, and scrolling never lock up
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        val params = WindowManager.LayoutParams(
            targetWidth,
            targetHeight,
            windowType,
            flags,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = settings.imagePosition.gravity
        val sideMargin = dpToPx(16f).roundToInt()
        params.x = when (settings.imagePosition) {
            OverlayPosition.TOP_LEFT, OverlayPosition.TOP_RIGHT -> sideMargin
            else -> 0
        }

        val baseVerticalPx = (screenHeight * settings.imagePosition.defaultVerticalBias).roundToInt()
        val customOffsetPx = (screenHeight * settings.verticalOffsetFraction).roundToInt()
        params.y = when (settings.imagePosition) {
            OverlayPosition.BOTTOM -> (baseVerticalPx - customOffsetPx).coerceAtLeast(dpToPx(24f).roundToInt())
            OverlayPosition.CENTER -> customOffsetPx
            else -> (baseVerticalPx + customOffsetPx).coerceAtLeast(dpToPx(28f).roundToInt())
        }

        return params
    }

    private fun createBadgeView(): TextView {
        val padH = dpToPx(10f).roundToInt()
        val padV = dpToPx(4f).roundToInt()
        val margin = dpToPx(10f).roundToInt()
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(999f)
            setColor(Color.argb(195, 15, 23, 42))
            setStroke(dpToPx(1f).roundToInt(), Color.argb(120, 45, 212, 191))
        }
        return TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(margin, margin, margin, margin)
            }
            background = bg
            setPadding(padH, padV, padH, padV)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            isAllCaps = false
        }
    }

    private fun roundedOutlineProvider(radiusPx: Float): ViewOutlineProvider =
        object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }

    private fun getScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.resources.displayMetrics)
}

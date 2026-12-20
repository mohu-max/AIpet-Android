package com.aipet.android.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.view.WindowManager
import com.aipet.android.monitor.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.roundToInt

data class CaptureResult(
    val changed: Boolean,
    val diffPercent: Float,
    val imageBase64: String?,
    val width: Int,
    val height: Int,
    val jpegKb: Double,
    val elapsedSec: Double,
    val isFirstFrame: Boolean = false
)

/**
 * Android 14 / 15 合规的纯内存跨应用截屏与画面变化检测引擎：
 * - 强制在 createVirtualDisplay() 前注册 MediaProjection.Callback；
 * - 单一 VirtualDisplay + ImageReader 复用，旋转屏幕时仅 resize + setSurface，避免 Android 14+ 重复创建异常；
 * - 正确处理 RGBA_8888 rowStride / rowPadding 防止画面斜纹花屏；
 * - 计算帧间差异率时自动遮罩悬浮小人与气泡矩形，杜绝自拍误触发；
 * - 全程在内存（ByteArrayOutputStream）中压缩与转 Base64，绝不写盘。
 */
class ScreenCaptureEngine(private val context: Context) {

    companion object {
        private const val THUMB_W = 160
        private const val THUMB_H = 90
        private const val PIXEL_CHANGE_DELTA = 15 // 0..255 luminance diff threshold
        private const val FIRST_FRAME_WAIT_BEFORE_REBUILD_MS = 1800L
        private const val FIRST_FRAME_POLL_MS = 45L
        private const val CAPTURE_HARD_TIMEOUT_MS = 5_000L
    }

    private val lock = Any()
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var handlerThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var captureWidth: Int = 0
    private var captureHeight: Int = 0
    private var captureDpi: Int = 0

    private var lastRawBitmap: Bitmap? = null
    private var lastThumbLuma: IntArray? = null
    private var lastThumbMask: BooleanArray? = null

    @Volatile
    private var active: Boolean = false

    fun isActive(): Boolean = active && mediaProjection != null && virtualDisplay != null

    fun resetDiffHistory() {
        synchronized(lock) {
            lastThumbLuma = null
            lastThumbMask = null
        }
    }

    fun startProjection(
        projection: MediaProjection,
        onStoppedBySystem: () -> Unit
    ) {
        stopProjection()

        val (w, h, dpi) = queryDisplayMetrics()
        val thread = HandlerThread("AIpet-ScreenCapture").apply { start() }
        val handler = Handler(thread.looper)

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                stopProjection()
                onStoppedBySystem()
            }
        }

        // Android 14+ requirement: MUST registerCallback BEFORE createVirtualDisplay
        projection.registerCallback(callback, handler)

        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        val vd = projection.createVirtualDisplay(
            "AIpetScreenCapture",
            w,
            h,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        synchronized(lock) {
            handlerThread = thread
            captureHandler = handler
            mediaProjection = projection
            projectionCallback = callback
            imageReader = reader
            virtualDisplay = vd
            captureWidth = w
            captureHeight = h
            captureDpi = dpi
            lastThumbLuma = null
            lastThumbMask = null
            lastRawBitmap?.recycle()
            lastRawBitmap = null
            active = true
        }
    }

    fun onDisplayConfigurationChanged() {
        if (!isActive()) return
        val (newW, newH, newDpi) = queryDisplayMetrics()
        synchronized(lock) {
            if (!active || virtualDisplay == null) return
            if (newW == captureWidth && newH == captureHeight && newDpi == captureDpi) return
            if (newW <= 0 || newH <= 0) return

            rebuildImageReaderSurfaceLocked(newW, newH, newDpi, reason = "屏幕尺寸/旋转变更")
        }
    }

    /**
     * 安全重建 ImageReader 并重新挂载到现有 VirtualDisplay（Android 14/15 严禁对同一 MediaProjection 重复 createVirtualDisplay）。
     * 调用方必须持有 lock。
     */
    private fun rebuildImageReaderSurfaceLocked(
        width: Int,
        height: Int,
        dpi: Int,
        reason: String
    ): Boolean {
        val vd = virtualDisplay ?: return false
        if (!active || width <= 0 || height <= 0) return false
        return try {
            runCatching { vd.setSurface(null) }
            runCatching { imageReader?.close() }
            val newReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            vd.resize(width, height, dpi)
            vd.setSurface(newReader.surface)
            imageReader = newReader
            captureWidth = width
            captureHeight = height
            captureDpi = dpi
            lastThumbLuma = null
            lastThumbMask = null
            lastRawBitmap?.recycle()
            lastRawBitmap = null
            true
        } catch (e: Exception) {
            AppLogger.w("ImageReader / VirtualDisplay 重建失败（$reason）：${e.localizedMessage ?: e.javaClass.simpleName}")
            false
        }
    }

    private fun trySafeRebuildImageReader(reason: String): Boolean {
        val (w, h, dpi) = queryDisplayMetrics()
        synchronized(lock) {
            if (!active || virtualDisplay == null) return false
            val targetW = w.takeIf { it > 0 } ?: captureWidth
            val targetH = h.takeIf { it > 0 } ?: captureHeight
            val targetDpi = dpi.takeIf { it > 0 } ?: captureDpi
            if (targetW <= 0 || targetH <= 0) return false
            AppLogger.w("检测到截屏画面通道异常（$reason），正在尝试安全重建 ImageReader 表面...")
            val ok = rebuildImageReaderSurfaceLocked(targetW, targetH, targetDpi, reason)
            if (ok) {
                AppLogger.i("ImageReader 表面已安全重建（${targetW}x${targetH}）")
            }
            return ok
        }
    }

    fun stopProjection() {
        val oldProjection: MediaProjection?
        val oldCallback: MediaProjection.Callback?
        val oldVd: VirtualDisplay?
        val oldReader: ImageReader?
        val oldThread: HandlerThread?

        synchronized(lock) {
            active = false
            oldVd = virtualDisplay
            oldReader = imageReader
            oldProjection = mediaProjection
            oldCallback = projectionCallback
            oldThread = handlerThread

            virtualDisplay = null
            imageReader = null
            mediaProjection = null
            projectionCallback = null
            captureHandler = null
            handlerThread = null
            lastThumbLuma = null
            lastThumbMask = null
            lastRawBitmap?.recycle()
            lastRawBitmap = null
        }

        runCatching { oldVd?.release() }
        runCatching { oldReader?.close() }
        if (oldProjection != null) {
            if (oldCallback != null) {
                runCatching { oldProjection.unregisterCallback(oldCallback) }
            }
            runCatching { oldProjection.stop() }
        }
        runCatching { oldThread?.quitSafely() }
    }

    suspend fun captureAndCheck(
        maxWidth: Int = 720,
        jpegQuality: Int = 75,
        diffThreshold: Float = 3.0f,
        excludeRects: List<Rect> = emptyList(),
        force: Boolean = false
    ): CaptureResult = try {
        withTimeout(CAPTURE_HARD_TIMEOUT_MS) {
            captureAndCheckInternal(
                maxWidth = maxWidth,
                jpegQuality = jpegQuality,
                diffThreshold = diffThreshold,
                excludeRects = excludeRects,
                force = force
            )
        }
    } catch (e: TimeoutCancellationException) {
        AppLogger.w("截屏获取画面超过 ${CAPTURE_HARD_TIMEOUT_MS / 1000}s 硬超时，已安全中止并尝试重建 ImageReader")
        trySafeRebuildImageReader("acquireLatestImage 等待超时")
        throw IllegalStateException("截屏等待超时（>${CAPTURE_HARD_TIMEOUT_MS / 1000}s），已尝试重建画面通道，请稍后重试。", e)
    }

    private suspend fun captureAndCheckInternal(
        maxWidth: Int,
        jpegQuality: Int,
        diffThreshold: Float,
        excludeRects: List<Rect>,
        force: Boolean
    ): CaptureResult = withContext(Dispatchers.Default) {
        if (!isActive()) {
            throw IllegalStateException("尚未开启屏幕共享授权，请先授权录屏后再试。")
        }

        val startNs = System.nanoTime()
        var acquireOutcome = withContext(Dispatchers.IO) { acquireLatestBitmap() }
        if (acquireOutcome.hadError && isActive()) {
            trySafeRebuildImageReader(acquireOutcome.errorMessage.ifBlank { "acquireLatestImage 异常" })
            acquireOutcome = withContext(Dispatchers.IO) { acquireLatestBitmap() }
        }
        var freshBitmap = acquireOutcome.bitmap

        // Wait briefly for a VirtualDisplay frame when no cached frame exists (fresh start / after rebuild / screen wake)
        if (freshBitmap == null && !hasCachedBitmap()) {
            var rebuiltOnce = acquireOutcome.hadError
            val rebuildAt = System.currentTimeMillis() + FIRST_FRAME_WAIT_BEFORE_REBUILD_MS
            while (freshBitmap == null && isActive()) {
                delay(FIRST_FRAME_POLL_MS)
                val poll = withContext(Dispatchers.IO) { acquireLatestBitmap() }
                freshBitmap = poll.bitmap
                if (freshBitmap != null) break

                if (poll.hadError && !rebuiltOnce) {
                    rebuiltOnce = true
                    trySafeRebuildImageReader(poll.errorMessage.ifBlank { "轮询帧画面异常" })
                } else if (!rebuiltOnce && System.currentTimeMillis() >= rebuildAt) {
                    rebuiltOnce = true
                    trySafeRebuildImageReader("长时间未收到 VirtualDisplay 帧画面")
                }
            }
        }

        val workingBitmap: Bitmap
        val isStaticReuse: Boolean

        synchronized(lock) {
            if (!active) {
                freshBitmap?.recycle()
                throw IllegalStateException("屏幕共享已停止。")
            }
            if (freshBitmap != null) {
                lastRawBitmap?.recycle()
                lastRawBitmap = freshBitmap
                workingBitmap = freshBitmap.copy(Bitmap.Config.ARGB_8888, false)
                isStaticReuse = false
            } else {
                val cached = lastRawBitmap
                    ?: throw IllegalStateException("暂未捕获到屏幕画面，请稍后重试。")
                workingBitmap = cached.copy(Bitmap.Config.ARGB_8888, false)
                isStaticReuse = true
            }
        }

        try {
            val screenW = workingBitmap.width
            val screenH = workingBitmap.height

            // Compute masked grayscale thumbnail diff (ignoring floating pet & bubble rects)
            val curLuma = computeGrayscaleThumb(workingBitmap)
            val curMask = buildExcludeMask(screenW, screenH, excludeRects)

            var isFirstFrame = false
            var diffPercent = 0f
            var shouldProceed = false

            synchronized(lock) {
                val prevLuma = lastThumbLuma
                val prevMask = lastThumbMask
                isFirstFrame = prevLuma == null

                diffPercent = when {
                    isFirstFrame -> 100f
                    isStaticReuse -> 0f
                    else -> computeMaskedDiffPercent(
                        prevLuma = prevLuma!!,
                        prevMask = prevMask,
                        curLuma = curLuma,
                        curMask = curMask
                    )
                }

                shouldProceed = force || isFirstFrame || (diffPercent >= diffThreshold)
                if (shouldProceed) {
                    lastThumbLuma = curLuma
                    lastThumbMask = curMask
                }
            }

            if (!shouldProceed) {
                val elapsed = (System.nanoTime() - startNs) / 1_000_000_000.0
                return@withContext CaptureResult(
                    changed = false,
                    diffPercent = diffPercent,
                    imageBase64 = null,
                    width = screenW,
                    height = screenH,
                    jpegKb = 0.0,
                    elapsedSec = elapsed,
                    isFirstFrame = isFirstFrame
                )
            }

            // Proportional downscale & in-memory JPEG + Base64 (never written to disk)
            val targetMaxW = maxWidth.coerceIn(320, 1440)
            val encodedBitmap = if (screenW > targetMaxW) {
                val ratio = targetMaxW.toFloat() / screenW.toFloat()
                val newH = (screenH * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(workingBitmap, targetMaxW, newH, true)
            } else {
                workingBitmap
            }

            val outW = encodedBitmap.width
            val outH = encodedBitmap.height
            val quality = jpegQuality.coerceIn(40, 95)

            val jpegBytes = ByteArrayOutputStream().use { baos ->
                encodedBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                baos.toByteArray()
            }

            if (encodedBitmap !== workingBitmap) {
                encodedBitmap.recycle()
            }

            val base64Str = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val elapsed = (System.nanoTime() - startNs) / 1_000_000_000.0

            CaptureResult(
                changed = true,
                diffPercent = diffPercent,
                imageBase64 = base64Str,
                width = outW,
                height = outH,
                jpegKb = jpegBytes.size / 1024.0,
                elapsedSec = elapsed,
                isFirstFrame = isFirstFrame
            )
        } finally {
            if (!workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun hasCachedBitmap(): Boolean = synchronized(lock) {
        lastRawBitmap != null && lastRawBitmap?.isRecycled == false
    }

    private data class AcquireOutcome(
        val bitmap: Bitmap?,
        val hadError: Boolean = false,
        val errorMessage: String = ""
    )

    private fun acquireLatestBitmap(): AcquireOutcome {
        var acquireError: String? = null
        val image: Image = synchronized(lock) {
            val reader = imageReader ?: return AcquireOutcome(null)
            try {
                reader.acquireLatestImage() ?: return AcquireOutcome(null)
            } catch (e: Exception) {
                acquireError = e.localizedMessage ?: e.javaClass.simpleName
                return@synchronized null
            }
        } ?: return if (acquireError != null) {
            AppLogger.w("ImageReader.acquireLatestImage() 抛出异常：$acquireError")
            AcquireOutcome(null, hadError = true, errorMessage = acquireError.orEmpty())
        } else {
            AcquireOutcome(null)
        }

        return try {
            AcquireOutcome(imageToBitmap(image))
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: e.javaClass.simpleName
            AppLogger.w("转换屏幕帧 Bitmap 失败：$msg")
            AcquireOutcome(null, hadError = true, errorMessage = msg)
        } finally {
            runCatching { image.close() }
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null

        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0 || rowStride <= 0) return null

        val rowPadding = (rowStride - pixelStride * width).coerceAtLeast(0)
        val paddedWidth = width + rowPadding / pixelStride
        if (paddedWidth <= 0) return null

        val paddedBitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        paddedBitmap.copyPixelsFromBuffer(buffer)

        return if (paddedWidth == width) {
            paddedBitmap
        } else {
            val cropped = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
            paddedBitmap.recycle()
            cropped
        }
    }

    private fun computeGrayscaleThumb(bitmap: Bitmap): IntArray {
        val thumb = Bitmap.createScaledBitmap(bitmap, THUMB_W, THUMB_H, true)
        val pixels = IntArray(THUMB_W * THUMB_H)
        thumb.getPixels(pixels, 0, THUMB_W, 0, 0, THUMB_W, THUMB_H)
        thumb.recycle()

        val luma = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            // Fast integer ITU-R BT.601 luminance
            luma[i] = (77 * r + 150 * g + 29 * b) shr 8
        }
        return luma
    }

    private fun buildExcludeMask(
        screenW: Int,
        screenH: Int,
        excludeRects: List<Rect>
    ): BooleanArray {
        val mask = BooleanArray(THUMB_W * THUMB_H)
        if (excludeRects.isEmpty() || screenW <= 0 || screenH <= 0) return mask

        val scaleX = THUMB_W.toFloat() / screenW.toFloat()
        val scaleY = THUMB_H.toFloat() / screenH.toFloat()
        val pad = 2 // 2 thumb pixels margin to safely absorb shadows / rounded corners

        for (rect in excludeRects) {
            if (rect.width() <= 0 || rect.height() <= 0) continue
            // Intersect safely with [0, screenW] x [0, screenH] to handle off-screen / negative pet coords
            val clampedLeft = rect.left.coerceIn(0, screenW)
            val clampedTop = rect.top.coerceIn(0, screenH)
            val clampedRight = rect.right.coerceIn(0, screenW)
            val clampedBottom = rect.bottom.coerceIn(0, screenH)
            if (clampedRight <= clampedLeft || clampedBottom <= clampedTop) continue

            val x0 = (floor(clampedLeft * scaleX).toInt() - pad).coerceIn(0, THUMB_W - 1)
            val y0 = (floor(clampedTop * scaleY).toInt() - pad).coerceIn(0, THUMB_H - 1)
            val x1 = (ceil(clampedRight * scaleX).toInt() + pad).coerceIn(x0, THUMB_W)
            val y1 = (ceil(clampedBottom * scaleY).toInt() + pad).coerceIn(y0, THUMB_H)

            for (y in y0 until y1) {
                val rowOffset = y * THUMB_W
                for (x in x0 until x1) {
                    mask[rowOffset + x] = true
                }
            }
        }
        return mask
    }

    private fun computeMaskedDiffPercent(
        prevLuma: IntArray,
        prevMask: BooleanArray?,
        curLuma: IntArray,
        curMask: BooleanArray
    ): Float {
        var validCount = 0
        var changedCount = 0

        for (i in curLuma.indices) {
            val maskedNow = curMask[i]
            val maskedPrev = prevMask != null && prevMask[i]
            if (maskedNow || maskedPrev) continue

            validCount++
            if (abs(curLuma[i] - prevLuma[i]) > PIXEL_CHANGE_DELTA) {
                changedCount++
            }
        }

        if (validCount <= 0) return 0f
        return (changedCount * 100f) / validCount.toFloat()
    }

    private fun queryDisplayMetrics(): Triple<Int, Int, Int> {
        val dpi = context.resources.displayMetrics.densityDpi.coerceAtLeast(160)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(
                bounds.width().coerceAtLeast(1),
                bounds.height().coerceAtLeast(1),
                dpi
            )
        } else {
            val dm = context.resources.displayMetrics
            Triple(
                dm.widthPixels.coerceAtLeast(1),
                dm.heightPixels.coerceAtLeast(1),
                dpi
            )
        }
    }
}

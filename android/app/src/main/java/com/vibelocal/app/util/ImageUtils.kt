package com.vibelocal.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Converts an image picked from the gallery to a JPEG data URL suitable
 * for a multimodal chat turn. With [maxDim] set (default 1024 px on the
 * long edge, quality 85) the image is downscaled to that cap first —
 * a cap only, never an upscale: a 300 px image stays 300 px. With
 * [maxDim] null it is sent at its original dimensions (still JPEG
 * re-encoded so EXIF orientation is baked in — a portrait photo does
 * not arrive sideways at the model). Returns null when the image
 * cannot be decoded.
 */
fun imageToDataUrl(context: Context, uri: Uri, maxDim: Int? = 1024): String? {
    return try {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        var sample = 1
        if (maxDim != null) {
            // Coarse power-of-two decode, stopping before it would
            // drop below the cap; the exact cap is applied after.
            while (width / (sample * 2) >= maxDim || height / (sample * 2) >= maxDim) sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val oriented = decoded.oriented(resolver, uri) ?: decoded
        if (oriented !== decoded) decoded.recycle()
        val bitmap = if (maxDim != null) oriented.cappedAt(maxDim) else oriented
        if (bitmap !== oriented) oriented.recycle()
        val out = ByteArrayOutputStream()
        val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        runCatching { bitmap.recycle() }
        if (!ok) return null
        val base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        "data:image/jpeg;base64,$base64"
    } catch (_: Exception) {
        null
    }
}

/**
 * Rotates [this] bitmap per its EXIF orientation tag (phone photos are
 * usually stored landscape with a 90° tag). Returns the same bitmap when
 * no rotation is needed, or a new one; the caller recycles the original
 * when they differ. Null when the orientation cannot be read.
 */
private fun Bitmap.oriented(resolver: android.content.ContentResolver, uri: Uri): Bitmap? {
    val degrees = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            when (ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
    }.getOrNull() ?: return null
    if (degrees == 0f) return this
    val matrix = Matrix().apply { postRotate(degrees) }
    return runCatching {
        Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }.getOrNull()
}

/**
 * Scales [this] down so its long edge is at most [maxDim] px,
 * preserving aspect ratio. Already-smaller images are returned
 * unchanged — the cap never upscales.
 */
private fun Bitmap.cappedAt(maxDim: Int): Bitmap {
    val longEdge = maxOf(width, height)
    if (longEdge <= maxDim) return this
    val scale = maxDim.toFloat() / longEdge
    val newWidth = (width * scale).toInt().coerceAtLeast(1)
    val newHeight = (height * scale).toInt().coerceAtLeast(1)
    return runCatching {
        Bitmap.createScaledBitmap(this, newWidth, newHeight, true)
    }.getOrDefault(this)
}

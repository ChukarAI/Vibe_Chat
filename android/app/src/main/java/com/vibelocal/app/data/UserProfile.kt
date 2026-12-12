package com.vibelocal.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.min

/**
 * The person using the app ("My Profile", user 2026-12-12): who they
 * are, what to call them, and the notes the model may know about
 * them. Stored only on this device (`<dataDir>/profile.json` plus
 * `profile-photo.jpg` in the app-private data directory) and folded
 * into the chat system prompt by ChatViewModel — it never leaves
 * the phone except as context for the local model the user loaded.
 *
 * The photo is shared with the model only when [sharePhotoWithModel]
 * is on AND the loaded model can actually see images (a vision
 * projector is loaded); a text-only model never receives it.
 */
data class UserProfile(
    val name: String = "",
    val callName: String = "",
    val about: String = "",
    val interests: String = "",
    val notes: String = "",
    val sharePhotoWithModel: Boolean = false,
    val hasPhoto: Boolean = false,
) {
    val isEmpty: Boolean
        get() = name.isBlank() && callName.isBlank() && about.isBlank() &&
            interests.isBlank() && notes.isBlank() && !hasPhoto

    /** Display name for the Settings card / greeting surfaces. */
    val displayName: String
        get() = callName.ifBlank { name }

    /**
     * The profile as system-prompt context, or null when the user
     * has told the app nothing. Only filled fields are included;
     * the framing tells the model this is the person it is talking
     * to, to use the preferred name, and not to recite the profile
     * back unprompted.
     */
    fun promptContext(): String? {
        val lines = mutableListOf<String>()
        if (name.isNotBlank()) lines += "Name: ${name.trim()}"
        if (callName.isNotBlank()) lines += "Call them: ${callName.trim()}"
        if (about.isNotBlank()) lines += "About them: ${about.trim()}"
        if (interests.isNotBlank()) lines += "Interests: ${interests.trim()}"
        if (notes.isNotBlank()) lines += "Notes: ${notes.trim()}"
        if (lines.isEmpty()) return null
        return buildString {
            append("The person you are talking to has shared this profile ")
            append("with you. Use it naturally — address them by their ")
            append("preferred name when it fits, remember their context, ")
            append("and do not recite this profile back unless asked.\n")
            append(lines.joinToString("\n"))
        }
    }
}

class UserProfileStore(
    private val context: Context,
    private val dataDirs: DataDirManager,
) {
    private fun file(): File = File(dataDirs.dataDirPath, "profile.json")
    private fun photoFile(): File = File(dataDirs.dataDirPath, "profile-photo.jpg")

    /** Absolute path of the stored photo, or null when none is set. */
    fun photoPath(): String? = photoFile().takeIf { it.isFile && it.length() > 0 }?.absolutePath

    suspend fun load(): UserProfile = withContext(Dispatchers.IO) {
        val stored = runCatching {
            val f = file()
            if (!f.isFile) null else JSONObject(f.readText())
        }.getOrNull()
        UserProfile(
            name = stored?.optString("name").orEmpty(),
            callName = stored?.optString("call_name").orEmpty(),
            about = stored?.optString("about").orEmpty(),
            interests = stored?.optString("interests").orEmpty(),
            notes = stored?.optString("notes").orEmpty(),
            sharePhotoWithModel = stored?.optBoolean("share_photo", false) ?: false,
            hasPhoto = photoPath() != null,
        )
    }

    suspend fun save(profile: UserProfile): UserProfile = withContext(Dispatchers.IO) {
        val json = JSONObject()
            .put("name", profile.name.trim())
            .put("call_name", profile.callName.trim())
            .put("about", profile.about.trim())
            .put("interests", profile.interests.trim())
            .put("notes", profile.notes.trim())
            .put("share_photo", profile.sharePhotoWithModel)
        runCatching { file().writeText(json.toString()) }
        profile.copy(hasPhoto = photoPath() != null)
    }

    /**
     * Imports a picked/captured photo: EXIF-orient, centre-crop to a
     * square, downscale to 512 px and store as JPEG in the
     * app-private data directory. The original is never copied
     * wholesale and nothing is uploaded anywhere. Returns false
     * when the image cannot be decoded.
     */
    suspend fun importPhoto(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val bitmap = decodeOriented(uri) ?: return@withContext false
        try {
            val side = min(bitmap.width, bitmap.height)
            val cropped = Bitmap.createBitmap(
                bitmap,
                (bitmap.width - side) / 2,
                (bitmap.height - side) / 2,
                side,
                side,
            )
            val scaled = if (side > PHOTO_PX) {
                Bitmap.createScaledBitmap(cropped, PHOTO_PX, PHOTO_PX, true)
            } else {
                cropped
            }
            val ok = runCatching {
                photoFile().outputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
            }.getOrDefault(false)
            if (scaled !== cropped) scaled.recycle()
            if (cropped !== bitmap) cropped.recycle()
            ok
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun removePhoto() = withContext(Dispatchers.IO) {
        runCatching { photoFile().delete() }
        Unit
    }

    /** The stored photo as a data URL for a vision model, or null. */
    suspend fun photoDataUrl(): String? = withContext(Dispatchers.IO) {
        val f = photoFile()
        if (!f.isFile || f.length() == 0L) return@withContext null
        runCatching {
            val base64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
            "data:image/jpeg;base64,$base64"
        }.getOrNull()
    }

    private fun decodeOriented(uri: Uri): Bitmap? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_DECODE_PX ||
            bounds.outHeight / sample > MAX_DECODE_PX
        ) {
            sample *= 2
        }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } ?: return null
        val degrees = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                when (
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrNull() ?: 0f
        if (degrees == 0f) {
            decoded
        } else {
            val rotated = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                Matrix().apply { postRotate(degrees) },
                true,
            )
            if (rotated !== decoded) decoded.recycle()
            rotated
        }
    }.getOrNull()

    private companion object {
        const val PHOTO_PX = 512
        const val MAX_DECODE_PX = 1024
    }
}

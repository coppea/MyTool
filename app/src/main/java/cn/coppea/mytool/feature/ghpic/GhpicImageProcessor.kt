package cn.coppea.mytool.feature.ghpic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Reads selected images once into memory and optionally re-encodes them as WebP
 * at original resolution (quality 75). GIFs are skipped; no local size or pixel limit.
 */
class GhpicImageProcessor(
    private val context: Context,
) {
    suspend fun prepare(uri: Uri, compress: Boolean): GhpicPreparedImage =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)
            val displayName = queryDisplayName(uri) ?: "image"

            val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("无法读取所选图片")

            val isGif = mimeType?.contains("gif", ignoreCase = true) == true ||
                displayName.endsWith(".gif", ignoreCase = true)

            var finalBytes = rawBytes
            var extOverride: String? = null

            if (compress && !isGif) {
                val webpBytes = tryEncodeWebp(rawBytes)
                if (webpBytes != null && webpBytes.isNotEmpty()) {
                    finalBytes = webpBytes
                    extOverride = "webp"
                }
            }

            val fileName = GhpicUrls.hashedFileName(
                bytes = finalBytes,
                extOverride = extOverride,
                originalName = displayName,
                mimeType = mimeType,
            )
            GhpicPreparedImage(
                fileName = fileName,
                displayLabel = displayName,
                bytes = finalBytes,
            )
        }

    private fun tryEncodeWebp(rawBytes: ByteArray): ByteArray? {
        var bitmap: Bitmap? = null
        return try {
            bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            } ?: return null

            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            val out = ByteArrayOutputStream()
            if (bitmap.compress(format, WEBP_QUALITY, out)) {
                out.toByteArray()
            } else {
                null
            }
        } catch (_: Throwable) {
            // Gracefully fall back to original bytes on OOM or unsupported formats.
            null
        } finally {
            bitmap?.recycle()
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()

    private companion object {
        const val WEBP_QUALITY = 75
    }
}

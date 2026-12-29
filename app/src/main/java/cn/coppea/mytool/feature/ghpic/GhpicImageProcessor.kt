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
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Reads selected images with bounded size (20 MiB) and optionally re-encodes them as WebP
 * at original resolution (quality 75) when within decode limits (8192 px per edge / 25 MP total).
 * GIFs are skipped.
 */
class GhpicImageProcessor(
    private val context: Context,
) {
    suspend fun prepare(uri: Uri, compress: Boolean): GhpicPreparedImage =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)
            val (queriedName, reportedSize) = queryFileMetadata(uri)
            val displayName = queriedName ?: "image"

            if (reportedSize != null && reportedSize > MAX_RAW_BYTES) {
                throw IllegalArgumentException(OVERSIZE_MESSAGE)
            }

            val rawBytes = resolver.openInputStream(uri)?.use { readBoundedBytes(it, MAX_RAW_BYTES) }
                ?: throw IllegalStateException("无法读取所选图片")
            if (rawBytes.isEmpty()) {
                throw IllegalStateException("所选图片为空")
            }

            val isGif = mimeType?.contains("gif", ignoreCase = true) == true ||
                displayName.endsWith(".gif", ignoreCase = true)

            var finalBytes = rawBytes
            var extOverride: String? = null

            if (compress && !isGif) {
                val webpBytes = tryEncodeWebp(rawBytes)
                if (webpBytes != null && webpBytes.isNotEmpty() && webpBytes.size <= MAX_RAW_BYTES) {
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
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    if (!isWithinDecodeLimits(info.size.width, info.size.height)) {
                        throw DecodeLimitExceededException()
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                if (!isWithinDecodeLimits(bounds.outWidth, bounds.outHeight)) {
                    return null
                }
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
        } catch (_: DecodeLimitExceededException) {
            null
        } catch (_: Throwable) {
            // Gracefully fall back to original bytes on OOM or unsupported formats.
            null
        } finally {
            bitmap?.recycle()
        }
    }

    private fun queryFileMetadata(uri: Uri): Pair<String?, Long?> = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else null
                name to size
            } else {
                null to null
            }
        } ?: (null to null)
    }.getOrDefault(null to null)

    private class DecodeLimitExceededException : RuntimeException()

    companion object {
        const val MAX_RAW_BYTES = 20 * 1024 * 1024
        const val MAX_DECODE_DIMENSION = 8_192
        const val MAX_DECODE_PIXELS = 25_000_000L
        internal const val OVERSIZE_MESSAGE = "图片超过 20 MB 限制，无法上传"
        private const val READ_BUFFER_BYTES = 8 * 1024
        private const val WEBP_QUALITY = 75

        internal fun isWithinDecodeLimits(width: Int, height: Int): Boolean {
            if (width <= 0 || height <= 0 || width > MAX_DECODE_DIMENSION || height > MAX_DECODE_DIMENSION) {
                return false
            }
            return width.toLong() * height.toLong() <= MAX_DECODE_PIXELS
        }

        internal fun readBoundedBytes(input: InputStream, maxBytes: Int = MAX_RAW_BYTES): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER_BYTES)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(OVERSIZE_MESSAGE)
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}

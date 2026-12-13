package com.lev.clipimage

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ClipboardImageHelper {

    private const val CLIPBOARD_OUT_DIR = "clipboard_out"
    private const val GALLERY_SUBDIR = "ClipImage"

    sealed class CopyResult {
        data class Success(val width: Int, val height: Int, val mimeType: String, val sizeBytes: Int) : CopyResult()
        data class Failure(val reason: String) : CopyResult()
    }

    sealed class SaveResult {
        data class Success(val displayName: String, val relativePath: String) : SaveResult()
        data object NoImage : SaveResult()
        data class Failure(val reason: String) : SaveResult()
    }

    data class ClipboardPreview(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val mimeType: String,
        val sizeBytes: Int
    )

    private data class ImagePayload(
        val bytes: ByteArray,
        val mimeType: String,
        val ext: String,
        val width: Int,
        val height: Int
    )

    fun copyImageUriToClipboard(context: Context, sourceUri: Uri): CopyResult {
        val payload = readImagePayload(context, sourceUri)
            ?: return CopyResult.Failure("无法读取或解析该图片")

        return try {
            val outDir = File(context.filesDir, CLIPBOARD_OUT_DIR).apply { mkdirs() }
            // Keep internal cache clean by removing previous temporary clipboard files
            outDir.listFiles()?.forEach { it.delete() }

            val outFile = File(outDir, "clip_${System.currentTimeMillis()}.${payload.ext}")
            outFile.writeBytes(payload.bytes)

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "Image", contentUri))

            CopyResult.Success(payload.width, payload.height, payload.mimeType, payload.bytes.size)
        } catch (e: Exception) {
            CopyResult.Failure(e.message ?: "写入剪贴板失败")
        }
    }

    fun inspectClipboardImage(context: Context): ClipboardPreview? {
        val uri = findClipboardImageUri(context) ?: return null
        val payload = readImagePayload(context, uri) ?: return null
        val previewBitmap = decodeSampledBitmap(payload.bytes, maxDim = 1080) ?: return null
        return ClipboardPreview(
            bitmap = previewBitmap,
            width = payload.width,
            height = payload.height,
            mimeType = payload.mimeType,
            sizeBytes = payload.bytes.size
        )
    }

    fun saveClipboardImageToGallery(context: Context): SaveResult {
        val uri = findClipboardImageUri(context) ?: return SaveResult.NoImage
        val payload = readImagePayload(context, uri) ?: return SaveResult.NoImage

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "ClipImage_$timestamp.${payload.ext}"

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relativePath = "${Environment.DIRECTORY_PICTURES}/$GALLERY_SUBDIR"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, payload.mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return SaveResult.Failure("无法创建相册媒体记录")

                resolver.openOutputStream(itemUri)?.use { out ->
                    out.write(payload.bytes)
                    out.flush()
                } ?: return SaveResult.Failure("无法打开相册输出流")

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)

                SaveResult.Success(displayName, relativePath)
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val targetDir = File(picturesDir, GALLERY_SUBDIR).apply { mkdirs() }
                val targetFile = File(targetDir, displayName)
                targetFile.writeBytes(payload.bytes)
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf(payload.mimeType),
                    null
                )
                SaveResult.Success(displayName, "Pictures/$GALLERY_SUBDIR")
            }
        } catch (e: Exception) {
            SaveResult.Failure(e.message ?: "保存失败")
        }
    }

    private fun findClipboardImageUri(context: Context): Uri? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return null
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri
            if (uri != null) {
                return uri
            }
        }
        return null
    }

    private fun readImagePayload(context: Context, uri: Uri): ImagePayload? {
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } ?: return null

        if (bytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null
        }

        val mime = resolveMimeType(context.contentResolver.getType(uri), bounds.outMimeType, bytes)
        val ext = mimeToExtension(mime)
        return ImagePayload(
            bytes = bytes,
            mimeType = mime,
            ext = ext,
            width = bounds.outWidth,
            height = bounds.outHeight
        )
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun resolveMimeType(resolverType: String?, decodedType: String?, bytes: ByteArray): String {
        if (!decodedType.isNullOrBlank() && decodedType.startsWith("image/")) {
            return decodedType
        }
        if (!resolverType.isNullOrBlank() && resolverType.startsWith("image/") && resolverType != "image/*") {
            return resolverType
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
        ) {
            return "image/gif"
        }
        return "image/png"
    }

    private fun mimeToExtension(mime: String): String {
        return when (mime.lowercase(Locale.US)) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            else -> "png"
        }
    }
}

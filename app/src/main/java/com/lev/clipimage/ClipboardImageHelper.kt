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
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ClipboardImageHelper {

    private const val CLIPBOARD_OUT_DIR = "clipboard_out"
    private const val GALLERY_SUBDIR = "ClipImage"
    private const val MAX_IMAGE_BYTES = 50L * 1024L * 1024L
    private const val STREAM_BUFFER_BYTES = 64 * 1024
    private const val MAX_RETAINED_TEMP_FILES = 3

    sealed class CopyResult {
        data class Success(
            val file: File,
            val contentUri: Uri,
            val width: Int,
            val height: Int,
            val mimeType: String,
            val sizeBytes: Long,
            val elapsedMs: Long
        ) : CopyResult()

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
        val sizeBytes: Long
    )

    sealed class ClipboardSnapshot {
        data class Image(val uri: Uri, val preview: ClipboardPreview) : ClipboardSnapshot()
        data class Text(val text: String) : ClipboardSnapshot()
        data object Empty : ClipboardSnapshot()
    }

    data class PreparedImage(
        val file: File,
        val contentUri: Uri,
        val width: Int,
        val height: Int,
        val mimeType: String,
        val sizeBytes: Long,
        val elapsedMs: Long
    )

    fun prepareImageFile(context: Context, sourceUri: Uri): PreparedImage? {
        val startMs = SystemClock.elapsedRealtime()
        val outDir = File(context.filesDir, CLIPBOARD_OUT_DIR).apply { mkdirs() }
        val tempFile = File(outDir, "clip_${System.currentTimeMillis()}.tmp")

        return try {
            val header = ByteArray(16)
            var headerLen = 0
            var totalBytes = 0L

            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (headerLen < header.size) {
                            val toCopy = minOf(read, header.size - headerLen)
                            System.arraycopy(buffer, 0, header, headerLen, toCopy)
                            headerLen += toCopy
                        }
                        totalBytes += read
                        if (totalBytes > MAX_IMAGE_BYTES) {
                            tempFile.delete()
                            return null
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: run {
                tempFile.delete()
                return null
            }

            if (totalBytes == 0L) {
                tempFile.delete()
                return null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                tempFile.delete()
                return null
            }

            val mime = resolveMimeType(
                context.contentResolver.getType(sourceUri),
                bounds.outMimeType,
                header,
                headerLen
            )
            val ext = mimeToExtension(mime)
            val finalFile = File(outDir, "clip_${System.currentTimeMillis()}.$ext")
            if (!tempFile.renameTo(finalFile)) {
                tempFile.delete()
                return null
            }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                finalFile
            )
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            cleanupOldTempFiles(outDir, keepFile = finalFile)

            PreparedImage(
                file = finalFile,
                contentUri = contentUri,
                width = bounds.outWidth,
                height = bounds.outHeight,
                mimeType = mime,
                sizeBytes = totalBytes,
                elapsedMs = elapsedMs
            )
        } catch (_: Exception) {
            tempFile.delete()
            null
        }
    }

    fun commitPreparedImageToClipboard(context: Context, prepared: PreparedImage) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "Image", prepared.contentUri))
    }

    /**
     * Streams the image directly to private storage (O(64KB) memory), validates headers,
     * and writes a FileProvider URI to the system clipboard with minimal latency.
     */
    fun copyImageUriToClipboard(context: Context, sourceUri: Uri): CopyResult {
        val prepared = prepareImageFile(context, sourceUri)
            ?: return CopyResult.Failure("无法读取或解析该图片")
        return try {
            commitPreparedImageToClipboard(context, prepared)
            CopyResult.Success(
                file = prepared.file,
                contentUri = prepared.contentUri,
                width = prepared.width,
                height = prepared.height,
                mimeType = prepared.mimeType,
                sizeBytes = prepared.sizeBytes,
                elapsedMs = prepared.elapsedMs
            )
        } catch (e: Exception) {
            CopyResult.Failure(e.message ?: "写入剪贴板失败")
        }
    }

    fun decodePreviewFromFile(
        file: File,
        width: Int,
        height: Int,
        mimeType: String,
        sizeBytes: Long
    ): ClipboardPreview? {
        if (!file.exists()) return null
        val sampleSize = calculateSampleSize(width, height, maxDim = 1080)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return ClipboardPreview(bitmap, width, height, mimeType, sizeBytes)
    }

    fun writeClipboardText(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ClipImage Text", text))
    }

    fun getPrimaryClipUri(context: Context): Uri? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).uri
    }

    fun inspectClipboardSnapshot(context: Context): ClipboardSnapshot {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return ClipboardSnapshot.Empty
        if (clip.itemCount == 0) return ClipboardSnapshot.Empty

        var fallbackText: String? = null
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            if (uri != null) {
                val preview = readPreviewFromUri(context, uri)
                if (preview != null) {
                    return ClipboardSnapshot.Image(uri, preview)
                }
            }
            if (fallbackText == null) {
                val direct = item.text?.toString()
                if (!direct.isNullOrEmpty()) {
                    fallbackText = direct
                } else {
                    val coerced = item.coerceToText(context)?.toString()
                    if (!coerced.isNullOrEmpty()) {
                        fallbackText = coerced
                    }
                }
            }
        }

        return if (!fallbackText.isNullOrEmpty()) {
            ClipboardSnapshot.Text(fallbackText)
        } else {
            ClipboardSnapshot.Empty
        }
    }

    fun saveClipboardImageToGallery(context: Context): SaveResult {
        val uri = findClipboardImageUri(context) ?: return SaveResult.NoImage
        val header = ByteArray(16)
        var headerLen = 0

        // Copy to a temporary file first to validate image headers without holding whole image in heap
        val tempFile = File(context.cacheDir, "save_${System.currentTimeMillis()}.tmp")
        return try {
            var totalBytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (headerLen < header.size) {
                            val toCopy = minOf(read, header.size - headerLen)
                            System.arraycopy(buffer, 0, header, headerLen, toCopy)
                            headerLen += toCopy
                        }
                        totalBytes += read
                        if (totalBytes > MAX_IMAGE_BYTES) {
                            return SaveResult.Failure("图片超过 50MB 限制")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return SaveResult.NoImage

            if (totalBytes == 0L) return SaveResult.NoImage

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return SaveResult.NoImage
            }

            val mime = resolveMimeType(
                context.contentResolver.getType(uri),
                bounds.outMimeType,
                header,
                headerLen
            )
            val ext = mimeToExtension(mime)
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "ClipImage_$timestamp.$ext"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relativePath = "${Environment.DIRECTORY_PICTURES}/$GALLERY_SUBDIR"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return SaveResult.Failure("无法创建相册媒体记录")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        tempFile.inputStream().use { it.copyTo(out, STREAM_BUFFER_BYTES) }
                        out.flush()
                    } ?: run {
                        resolver.delete(itemUri, null, null)
                        return SaveResult.Failure("无法打开相册输出流")
                    }

                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    val updated = resolver.update(itemUri, values, null, null)
                    if (updated <= 0) {
                        resolver.delete(itemUri, null, null)
                        return SaveResult.Failure("无法完成相册媒体状态更新")
                    }
                } catch (e: Exception) {
                    resolver.delete(itemUri, null, null)
                    throw e
                }

                SaveResult.Success(displayName, relativePath)
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val targetDir = File(picturesDir, GALLERY_SUBDIR).apply { mkdirs() }
                val targetFile = File(targetDir, displayName)
                tempFile.copyTo(targetFile, overwrite = true)
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf(mime),
                    null
                )
                SaveResult.Success(displayName, "Pictures/$GALLERY_SUBDIR")
            }
        } catch (e: Exception) {
            SaveResult.Failure(e.message ?: "保存失败")
        } finally {
            tempFile.delete()
        }
    }

    private fun readPreviewFromUri(context: Context, uri: Uri): ClipboardPreview? {
        val tempFile = File(context.cacheDir, "preview_${System.currentTimeMillis()}.tmp")
        return try {
            val header = ByteArray(16)
            var headerLen = 0
            var totalBytes = 0L

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (headerLen < header.size) {
                            val toCopy = minOf(read, header.size - headerLen)
                            System.arraycopy(buffer, 0, header, headerLen, toCopy)
                            headerLen += toCopy
                        }
                        totalBytes += read
                        if (totalBytes > MAX_IMAGE_BYTES) return null
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return null

            if (totalBytes == 0L) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val mime = resolveMimeType(
                context.contentResolver.getType(uri),
                bounds.outMimeType,
                header,
                headerLen
            )
            decodePreviewFromFile(tempFile, bounds.outWidth, bounds.outHeight, mime, totalBytes)
        } catch (_: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    private fun cleanupOldTempFiles(outDir: File, keepFile: File) {
        val files = outDir.listFiles()
            ?.filter { it.absolutePath != keepFile.absolutePath }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (files.size >= MAX_RETAINED_TEMP_FILES) {
            files.drop(MAX_RETAINED_TEMP_FILES - 1).forEach { it.delete() }
        }
    }

    private fun findClipboardImageUri(context: Context): Uri? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return null
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri
            if (uri != null) return uri
        }
        return null
    }

    private fun calculateSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sampleSize = 1
        while (width / sampleSize > maxDim || height / sampleSize > maxDim) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun resolveMimeType(
        resolverType: String?,
        decodedType: String?,
        header: ByteArray,
        headerLen: Int
    ): String {
        if (!decodedType.isNullOrBlank() && decodedType.startsWith("image/")) {
            return decodedType
        }
        if (!resolverType.isNullOrBlank() && resolverType.startsWith("image/") && resolverType != "image/*") {
            return resolverType
        }
        if (headerLen >= 4 &&
            header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        if (headerLen >= 3 &&
            header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (headerLen >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        if (headerLen >= 3 &&
            header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()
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

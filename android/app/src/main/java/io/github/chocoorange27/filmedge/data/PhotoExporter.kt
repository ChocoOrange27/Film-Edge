package io.github.chocoorange27.filmedge.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import io.github.chocoorange27.filmedge.core.FilmSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

data class ExportedPhoto(
    val displayName: String,
    val uri: Uri,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val backend: String,
    val seconds: Double,
)

/**
 * Encodes rendered RGBA8 bitmaps to 8-bit sRGB JPEG or PNG and saves them
 * atomically either to the system "Pictures/Film Edge" gallery (MediaStore
 * IS_PENDING) or a persisted custom SAF directory.
 */
class PhotoExporter(private val context: Context) {

    suspend fun saveRenderedBitmap(
        bitmap: Bitmap,
        record: PhotoRecord,
        settings: FilmSettings,
        mode: ExportDestinationMode,
        customTreeUri: Uri?,
        backend: String,
        seconds: Double,
    ): ExportedPhoto = withContext(Dispatchers.IO) {
        val isPng = settings.exportFormat == "png"
        val ext = if (isPng) "png" else "jpg"
        val mime = if (isPng) "image/png" else "image/jpeg"
        val baseName = buildBaseName(record, settings)

        val encodedBitmap = if (!isPng && bitmap.hasAlpha()) {
            flattenOnWarmWhite(bitmap)
        } else {
            bitmap
        }

        try {
            val (savedUri, finalName) = when (mode) {
                ExportDestinationMode.CUSTOM_SAF -> {
                    val tree = customTreeUri
                        ?: throw IllegalStateException("未选择自定义导出目录，请重新选择或切回系统相册")
                    saveToSafTree(tree, baseName, ext, mime, encodedBitmap, isPng, settings.quality)
                }
                ExportDestinationMode.GALLERY -> {
                    saveToMediaStore(baseName, ext, mime, encodedBitmap, isPng, settings.quality)
                }
            }
            ExportedPhoto(
                displayName = finalName,
                uri = savedUri,
                mimeType = mime,
                width = bitmap.width,
                height = bitmap.height,
                backend = backend,
                seconds = seconds,
            )
        } finally {
            if (encodedBitmap !== bitmap) encodedBitmap.recycle()
        }
    }

    fun buildShareIntent(exported: ExportedPhoto): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = exported.mimeType
            putExtra(Intent.EXTRA_STREAM, exported.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "分享成片")
    }

    fun buildViewIntent(exported: ExportedPhoto): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(exported.uri, exported.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun saveToMediaStore(
        baseName: String,
        ext: String,
        mime: String,
        bitmap: Bitmap,
        isPng: Boolean,
        quality: Int,
    ): Pair<Uri, String> {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME/"
        val existing = queryExistingMediaStoreNames(relativePath)
        val fileName = pickUniqueFileName(baseName, ext, existing)

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法在系统相册「$ALBUM_NAME」中创建文件")
        try {
            resolver.openOutputStream(uri)?.use { stream ->
                writeBitmap(bitmap, isPng, quality, stream)
            } ?: throw IllegalStateException("无法写入相册输出流")
            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, publish, null, null)
            return uri to fileName
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun saveToSafTree(
        treeUri: Uri,
        baseName: String,
        ext: String,
        mime: String,
        bitmap: Bitmap,
        isPng: Boolean,
        quality: Int,
    ): Pair<Uri, String> {
        val resolver = context.contentResolver
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrElse { throw IllegalStateException("所选导出文件夹不可访问，请重新授权") }
        val existing = queryExistingSafNames(treeUri, rootDocId)
        val fileName = pickUniqueFileName(baseName, ext, existing)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val createdUri = runCatching {
            DocumentsContract.createDocument(resolver, parentDocUri, mime, fileName)
        }.getOrNull() ?: throw IllegalStateException("无法在自定义目录创建文件，请确认存储权限有效")

        try {
            resolver.openOutputStream(createdUri, "w")?.use { stream ->
                writeBitmap(bitmap, isPng, quality, stream)
            } ?: throw IllegalStateException("无法写入自定义目录文件流")
            return createdUri to fileName
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
            throw e
        }
    }

    private fun writeBitmap(bitmap: Bitmap, isPng: Boolean, quality: Int, stream: OutputStream) {
        val format = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val q = if (isPng) 100 else quality.coerceIn(40, 100)
        if (!bitmap.compress(format, q, stream)) {
            throw IllegalStateException("图片编码失败")
        }
        stream.flush()
    }

    private fun flattenOnWarmWhite(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(WARM_WHITE_BG)
        canvas.drawBitmap(source, 0f, 0f, null)
        return out
    }

    private fun queryExistingMediaStoreNames(relativePath: String): Set<String> {
        val result = HashSet<String>()
        val projection = arrayOf(MediaStore.Images.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} = ?"
        val args = arrayOf(relativePath)
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                val col = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (col >= 0) cursor.getString(col)?.let { result.add(it.lowercase()) }
                }
            }
        }
        return result
    }

    private fun queryExistingSafNames(treeUri: Uri, rootDocId: String): Set<String> {
        val result = HashSet<String>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val col = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (col >= 0) cursor.getString(col)?.let { result.add(it.lowercase()) }
                }
            }
        }
        return result
    }

    private fun buildBaseName(record: PhotoRecord, settings: FilmSettings): String {
        val rawStem = if (record.isDemo) {
            "demo-street"
        } else {
            record.name.substringBeforeLast('.', record.name)
        }
        val combined = "$rawStem${settings.exportSuffix}"
        return combined
            .replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001f]"), "_")
            .trimEnd('.', ' ')
            .take(150)
            .ifEmpty { "photo" }
    }

    private fun pickUniqueFileName(baseName: String, ext: String, existingLower: Set<String>): String {
        val first = "$baseName.$ext"
        if (first.lowercase() !in existingLower) return first
        for (i in 2..9999) {
            val candidate = "${baseName}_$i.$ext"
            if (candidate.lowercase() !in existingLower) return candidate
        }
        throw IllegalStateException("同名导出文件过多，请整理导出目录")
    }

    companion object {
        const val ALBUM_NAME = "Film Edge"
        private val WARM_WHITE_BG = Color.rgb(246, 244, 240)
    }
}

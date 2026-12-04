package io.github.chocoorange27.filmedge.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import io.github.chocoorange27.filmedge.core.ImageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PhotoRecord(
    val id: String,
    val name: String,
    val uri: Uri?,
    val width: Int,
    val height: Int,
    val hasAlpha: Boolean,
    val isDemo: Boolean = false,
    val thumbnail: Bitmap? = null,
) {
    val imageSize: ImageSize get() = ImageSize(width, height)
}

data class DecodedPreviewSource(
    val bitmap: Bitmap,
    val proxyRgba: ByteArray,
    val proxyWidth: Int,
    val proxyHeight: Int,
)

/**
 * Read-only photo importer, EXIF/sRGB normalizer, SAF folder scanner, and
 * bounded 3-entry preview source cache.
 */
class PhotoImporter(private val context: Context) {
    private val cacheMutex = Mutex()
    private val previewCache = object : LinkedHashMap<String, DecodedPreviewSource>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DecodedPreviewSource>?): Boolean =
            size > MAX_PREVIEW_CACHE
    }

    suspend fun loadDemoPhoto(): PhotoRecord = withContext(Dispatchers.IO) {
        val bytes = AssetExtractor.readDemoBytes(context)
        var natW = 0
        var natH = 0
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        val thumb = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            natW = info.size.width
            natH = info.size.height
            configureSrgbSoftware(decoder, info.size.width, info.size.height, THUMB_W, THUMB_H)
        }
        PhotoRecord(
            id = DEMO_ID,
            name = "路灯与月亮",
            uri = null,
            width = max(1, natW),
            height = max(1, natH),
            hasAlpha = false,
            isDemo = true,
            thumbnail = thumb,
        )
    }

    /**
     * Imports one or more URIs (from PhotoPicker or Share Intent).
     * When [copyToCache] is true (e.g. transient ACTION_SEND grants), copies
     * stream into app cache so later exports still succeed after URI grant ends.
     */
    suspend fun importUris(
        uris: List<Uri>,
        copyToCache: Boolean = false,
    ): Pair<List<PhotoRecord>, List<String>> = withContext(Dispatchers.IO) {
        val imported = mutableListOf<PhotoRecord>()
        val errors = mutableListOf<String>()
        for (rawUri in uris) {
            runCatching {
                val effectiveUri = if (copyToCache) copyUriToCache(rawUri) else rawUri
                decodePhotoRecord(effectiveUri, displayNameFor(rawUri))
            }.onSuccess { imported.add(it) }
                .onFailure { err ->
                    val name = runCatching { displayNameFor(rawUri) }.getOrDefault(rawUri.lastPathSegment ?: "图片")
                    errors.add("$name：${err.message ?: "无法读取图片"}")
                }
        }
        imported to errors
    }

    /**
     * Recursively scans a SAF folder tree (up to depth 8, max 5,000 images),
     * naturally sorted by filename, skipping hidden dotfiles.
     */
    suspend fun importFolder(treeUri: Uri): Pair<List<PhotoRecord>, List<String>> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val found = ArrayList<Pair<Uri, String>>()
        scanDirectory(treeUri, rootDocId, depth = 0, out = found)
        val imported = ArrayList<PhotoRecord>(found.size)
        val errors = ArrayList<String>()
        for ((docUri, name) in found) {
            runCatching { decodePhotoRecord(docUri, name) }
                .onSuccess { imported.add(it) }
                .onFailure { err -> errors.add("$name：${err.message ?: "无法解码"}") }
        }
        imported to errors
    }

    private fun scanDirectory(
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        out: MutableList<Pair<Uri, String>>,
    ) {
        if (depth > MAX_FOLDER_DEPTH || out.size >= MAX_FOLDER_IMAGES) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val entries = ArrayList<Triple<String, String, String>>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                if (name.startsWith(".")) continue
                entries.add(Triple(docId, name, mime))
            }
        }
        entries.sortWith { a, b -> compareNatural(a.second, b.second) }
        for ((docId, name, mime) in entries) {
            if (out.size >= MAX_FOLDER_IMAGES) break
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                scanDirectory(treeUri, docId, depth + 1, out)
            } else if (isSupportedImage(name, mime)) {
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                out.add(docUri to name)
            }
        }
    }

    suspend fun getPreviewSource(record: PhotoRecord): DecodedPreviewSource {
        cacheMutex.withLock {
            previewCache[record.id]?.let { return it }
        }
        val decoded = withContext(Dispatchers.IO) {
            val bitmap = decodeScaledBitmap(record, PREVIEW_SOURCE_MAX_SIDE, PREVIEW_SOURCE_MAX_SIDE)
            val (proxyRgba, pw, ph) = buildScatterProxy(bitmap)
            DecodedPreviewSource(bitmap, proxyRgba, pw, ph)
        }
        cacheMutex.withLock {
            previewCache[record.id] = decoded
        }
        return decoded
    }

    /**
     * Decodes a source bitmap sized appropriately for an export target, keeping
     * memory safe on mobile devices while preserving full sharpness inside the gate.
     */
    suspend fun decodeForExport(
        record: PhotoRecord,
        maxSourceWidth: Int,
        maxSourceHeight: Int,
    ): Bitmap = withContext(Dispatchers.IO) {
        val targetW = min(record.width, max(1, maxSourceWidth))
        val targetH = min(record.height, max(1, maxSourceHeight))
        // Cap source pixels at 32 MP so RGBA8 bitmap fits safely inside mobile RAM.
        val pixels = targetW.toLong() * targetH.toLong()
        val (clampedW, clampedH) = if (pixels > MAX_EXPORT_SOURCE_PIXELS) {
            val s = kotlin.math.sqrt(MAX_EXPORT_SOURCE_PIXELS.toDouble() / pixels.toDouble())
            max(1, (targetW * s).roundToInt()) to max(1, (targetH * s).roundToInt())
        } else {
            targetW to targetH
        }
        decodeScaledBitmap(record, clampedW, clampedH)
    }

    suspend fun evictPreview(id: String) {
        cacheMutex.withLock { previewCache.remove(id) }
    }

    suspend fun clearPreviewCache() {
        cacheMutex.withLock { previewCache.clear() }
    }

    private fun decodePhotoRecord(uri: Uri, name: String): PhotoRecord {
        var natW = 0
        var natH = 0
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val thumb = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            natW = info.size.width
            natH = info.size.height
            configureSrgbSoftware(decoder, info.size.width, info.size.height, THUMB_W, THUMB_H)
        }
        if (natW <= 0 || natH <= 0) throw IllegalArgumentException("无法读取图片尺寸")
        val hasAlpha = thumb.hasAlpha()
        return PhotoRecord(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "未命名照片" },
            uri = uri,
            width = natW,
            height = natH,
            hasAlpha = hasAlpha,
            isDemo = false,
            thumbnail = thumb,
        )
    }

    private fun decodeScaledBitmap(record: PhotoRecord, maxW: Int, maxH: Int): Bitmap {
        val source = if (record.isDemo || record.uri == null) {
            ImageDecoder.createSource(ByteBuffer.wrap(AssetExtractor.readDemoBytes(context)))
        } else {
            ImageDecoder.createSource(context.contentResolver, record.uri)
        }
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            configureSrgbSoftware(decoder, info.size.width, info.size.height, maxW, maxH)
        }
    }

    private fun configureSrgbSoftware(
        decoder: ImageDecoder,
        srcW: Int,
        srcH: Int,
        maxW: Int,
        maxH: Int,
    ) {
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val scale = min(1.0, min(maxW.toDouble() / max(1, srcW), maxH.toDouble() / max(1, srcH)))
        if (scale < 1.0) {
            decoder.setTargetSize(
                max(1, (srcW * scale).roundToInt()),
                max(1, (srcH * scale).roundToInt()),
            )
        }
    }

    private fun buildScatterProxy(source: Bitmap): Triple<ByteArray, Int, Int> {
        val scale = min(1.0, PROXY_MAX_SIDE.toDouble() / max(source.width, source.height))
        val pw = max(1, (source.width * scale).roundToInt())
        val ph = max(1, (source.height * scale).roundToInt())
        val scaled = if (pw == source.width && ph == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, pw, ph, true)
        }
        val pixels = IntArray(pw * ph)
        scaled.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        if (scaled !== source) scaled.recycle()
        // getPixels returns unpremultiplied ARGB ints -> convert to straight RGBA8 bytes.
        val rgba = ByteArray(pw * ph * 4)
        var out = 0
        for (px in pixels) {
            rgba[out++] = ((px ushr 16) and 0xFF).toByte()
            rgba[out++] = ((px ushr 8) and 0xFF).toByte()
            rgba[out++] = (px and 0xFF).toByte()
            rgba[out++] = ((px ushr 24) and 0xFF).toByte()
        }
        return Triple(rgba, pw, ph)
    }

    private fun copyUriToCache(uri: Uri): Uri {
        val dir = File(context.cacheDir, "shared_imports").apply { mkdirs() }
        val origName = displayNameFor(uri).replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fff]"), "_")
        val dest = File(dir, "${UUID.randomUUID()}_${origName.take(64)}")
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("无法打开分享的图片流")
        return Uri.fromFile(dest)
    }

    private fun displayNameFor(uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "").name
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "photo.jpg"
    }

    private fun isSupportedImage(name: String, mime: String): Boolean {
        val lower = name.lowercase()
        if (SUPPORTED_EXTENSIONS.any { lower.endsWith(it) }) return true
        return mime in SUPPORTED_MIMES
    }

    companion object {
        const val DEMO_ID = "demo-street"
        private const val THUMB_W = 240
        private const val THUMB_H = 180
        private const val PREVIEW_SOURCE_MAX_SIDE = 1600
        private const val PROXY_MAX_SIDE = 512
        private const val MAX_PREVIEW_CACHE = 3
        private const val MAX_FOLDER_DEPTH = 8
        private const val MAX_FOLDER_IMAGES = 5000
        private const val MAX_EXPORT_SOURCE_PIXELS = 32_000_000L

        private val SUPPORTED_EXTENSIONS = listOf(".jpg", ".jpeg", ".png", ".heic", ".heif", ".webp")
        private val SUPPORTED_MIMES = setOf("image/jpeg", "image/png", "image/heic", "image/heif", "image/webp")

        fun compareNatural(a: String, b: String): Int {
            var ia = 0
            var ib = 0
            while (ia < a.length && ib < b.length) {
                val ca = a[ia]
                val cb = b[ib]
                if (ca.isDigit() && cb.isDigit()) {
                    var ea = ia
                    while (ea < a.length && a[ea].isDigit()) ea++
                    var eb = ib
                    while (eb < b.length && b[eb].isDigit()) eb++
                    val na = a.substring(ia, ea).trimStart('0')
                    val nb = b.substring(ib, eb).trimStart('0')
                    if (na.length != nb.length) return na.length.compareTo(nb.length)
                    val cmp = na.compareTo(nb)
                    if (cmp != 0) return cmp
                    ia = ea
                    ib = eb
                } else {
                    val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                    if (cmp != 0) return cmp
                    ia++
                    ib++
                }
            }
            return a.length.compareTo(b.length)
        }
    }
}

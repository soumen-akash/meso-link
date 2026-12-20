package app.reeldrop.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.StorageLocationType
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class SavedMediaResult(
    val filePath: String?,
    val contentUri: String?,
    val fileSizeBytes: Long,
    val locationLabel: String
)

object StorageRouter {

    fun sanitizeFileName(raw: String, maxLen: Int = 80): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return (cleaned.ifBlank { "MesoLink_Media" }).take(maxLen)
    }

    fun mimeTypeForExtension(ext: String, kind: MediaKind): String {
        return when (ext.lowercase(Locale.US)) {
            "mp4" -> "video/mp4"
            "webm" -> if (kind == MediaKind.AUDIO) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            else -> if (kind == MediaKind.AUDIO) "audio/*" else "video/*"
        }
    }

    fun saveStagedFile(
        context: Context,
        stagedFile: File,
        displayBaseName: String,
        ext: String,
        mediaKind: MediaKind,
        storageType: StorageLocationType,
        customTreeUri: String?,
        customFolderLabel: String?
    ): SavedMediaResult {
        val safeBase = sanitizeFileName(displayBaseName)
        val cleanExt = ext.lowercase(Locale.US).ifBlank { if (mediaKind == MediaKind.AUDIO) "mp3" else "mp4" }
        val fileName = "$safeBase.$cleanExt"
        val mime = mimeTypeForExtension(cleanExt, mediaKind)
        val sizeBytes = stagedFile.length()

        if (storageType == StorageLocationType.CUSTOM_SAF && !customTreeUri.isNullOrBlank()) {
            val safResult = runCatching {
                saveToCustomSaf(context, stagedFile, fileName, mime, customTreeUri, customFolderLabel, sizeBytes)
            }.getOrNull()
            if (safResult != null) return safResult
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveViaMediaStoreApi29(context, stagedFile, fileName, mime, mediaKind, storageType, sizeBytes)
        }

        return saveToLegacyPublicDir(context, stagedFile, safeBase, cleanExt, mime, mediaKind, storageType, sizeBytes)
    }

    private fun saveToCustomSaf(
        context: Context,
        stagedFile: File,
        fileName: String,
        mime: String,
        treeUriStr: String,
        customFolderLabel: String?,
        sizeBytes: Long
    ): SavedMediaResult {
        val treeUri = Uri.parse(treeUriStr)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Selected folder is no longer accessible")

        val uniqueName = ensureUniqueDocName(rootDoc, fileName)
        val docFile = rootDoc.createFile(mime, uniqueName)
            ?: error("Unable to create file in selected folder")

        context.contentResolver.openOutputStream(docFile.uri, "w")?.use { out ->
            FileInputStream(stagedFile).use { input ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        } ?: error("Cannot write to selected folder")

        return SavedMediaResult(
            filePath = null,
            contentUri = docFile.uri.toString(),
            fileSizeBytes = sizeBytes,
            locationLabel = customFolderLabel?.ifBlank { null } ?: rootDoc.name ?: "Custom Folder"
        )
    }

    private fun ensureUniqueDocName(dir: DocumentFile, fileName: String): String {
        if (dir.findFile(fileName) == null) return fileName
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        for (i in 1..99) {
            val candidate = "$base ($i)$ext"
            if (dir.findFile(candidate) == null) return candidate
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    private fun saveViaMediaStoreApi29(
        context: Context,
        stagedFile: File,
        fileName: String,
        mime: String,
        mediaKind: MediaKind,
        storageType: StorageLocationType,
        sizeBytes: Long
    ): SavedMediaResult {
        val resolver = context.contentResolver
        val usePublicMediaFolder = storageType == StorageLocationType.MEDIA_PUBLIC

        val (collection, relativePath, label) = if (usePublicMediaFolder) {
            if (mediaKind == MediaKind.AUDIO) {
                Triple(
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    "${Environment.DIRECTORY_MUSIC}/MesoLink",
                    "Music/MesoLink"
                )
            } else {
                Triple(
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    "${Environment.DIRECTORY_MOVIES}/MesoLink",
                    "Movies/MesoLink"
                )
            }
        } else {
            Triple(
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                "${Environment.DIRECTORY_DOWNLOADS}/MesoLink",
                "Downloads/MesoLink"
            )
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val insertedUri = resolver.insert(collection, values)
            ?: error("MediaStore could not allocate output entry")

        try {
            resolver.openOutputStream(insertedUri, "w")?.use { out ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: error("Failed to open MediaStore output stream")

            val publish = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publish, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(insertedUri, null, null) }
            throw t
        }

        return SavedMediaResult(
            filePath = null,
            contentUri = insertedUri.toString(),
            fileSizeBytes = sizeBytes,
            locationLabel = label
        )
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyPublicDir(
        context: Context,
        stagedFile: File,
        baseName: String,
        ext: String,
        mime: String,
        mediaKind: MediaKind,
        storageType: StorageLocationType,
        sizeBytes: Long
    ): SavedMediaResult {
        val (rootDir, label) = if (storageType == StorageLocationType.MEDIA_PUBLIC) {
            val type = if (mediaKind == MediaKind.AUDIO) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            val dirName = if (mediaKind == MediaKind.AUDIO) "Music/MesoLink" else "Movies/MesoLink"
            File(Environment.getExternalStoragePublicDirectory(type), "MesoLink") to dirName
        } else {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MesoLink") to "Downloads/MesoLink"
        }

        val targetDir = if (rootDir.exists() || rootDir.mkdirs()) rootDir else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "MesoLink").apply { mkdirs() }
        }

        var target = File(targetDir, "$baseName.$ext")
        var idx = 1
        while (target.exists() && idx < 100) {
            target = File(targetDir, "$baseName ($idx).$ext")
            idx++
        }

        stagedFile.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)

        return SavedMediaResult(
            filePath = target.absolutePath,
            contentUri = null,
            fileSizeBytes = sizeBytes,
            locationLabel = label
        )
    }

    fun deleteSavedMedia(context: Context, filePath: String?, contentUri: String?): Boolean {
        var deleted = false
        if (!contentUri.isNullOrBlank()) {
            deleted = runCatching {
                val uri = Uri.parse(contentUri)
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) true else DocumentFile.fromSingleUri(context, uri)?.delete() == true
            }.getOrDefault(false)
        }
        if (!deleted && !filePath.isNullOrBlank()) {
            deleted = runCatching { File(filePath).delete() }.getOrDefault(false)
        }
        return deleted
    }

    fun resolvePlayableUri(context: Context, filePath: String?, contentUri: String?): Uri? {
        if (!contentUri.isNullOrBlank()) {
            val uri = Uri.parse(contentUri)
            val exists = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (exists) return uri
        }
        if (!filePath.isNullOrBlank()) {
            val file = File(filePath)
            if (file.exists()) {
                return androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }
        }
        return null
    }
}

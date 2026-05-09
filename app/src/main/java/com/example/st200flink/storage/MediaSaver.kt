package com.example.st200flink.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import com.example.st200flink.data.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

class MediaSaver(
    private val context: Context,
) {
    private val resolver = context.contentResolver

    suspend fun existsInGallery(entry: MediaEntry): Boolean =
        withContext(Dispatchers.IO) {
            val displayName = cleanFilename(entry.title)
            val collection = collectionFor(entry)

            val projection = arrayOf(BaseColumns._ID)

            val selection: String
            val args: Array<String>

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                selection =
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                args = arrayOf(displayName, RELATIVE_PATH)
            } else {
                selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=?"
                args = arrayOf(displayName)
            }

            resolver.query(
                collection,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        }

    suspend fun downloadToGallery(entry: MediaEntry): Uri =
        withContext(Dispatchers.IO) {
            val url = entry.fullUrl ?: error("No full URL for ${entry.title}")
            val displayName = cleanFilename(entry.title)
            val mimeType = mimeTypeFor(entry)
            val collection = collectionFor(entry)

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(collection, values)
                ?: error("Could not create MediaStore item")

            try {
                val connection = URL(url).openConnection().apply {
                    connectTimeout = 10_000
                    readTimeout = 60_000
                }

                connection.getInputStream().use { input ->
                    resolver.openOutputStream(uri)?.use { output ->
                        input.copyTo(output)
                    } ?: error("Could not open output stream")
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(uri, doneValues, null, null)
                }

                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }

    private fun collectionFor(entry: MediaEntry): Uri {
        return if (isVideo(entry)) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
    }

    private fun mimeTypeFor(entry: MediaEntry): String {
        return if (isVideo(entry)) {
            "video/mp4"
        } else {
            "image/jpeg"
        }
    }

    private fun isVideo(entry: MediaEntry): Boolean {
        val text = "${entry.title} ${entry.protocolInfo} ${entry.fullUrl}".lowercase()
        return text.contains(".mp4") || text.contains("video/")
    }

    private fun cleanFilename(name: String): String {
        return name
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifBlank { "downloaded_file.jpg" }
    }

    companion object {
        private const val RELATIVE_PATH = "Pictures/ST200FLink/"
    }
}
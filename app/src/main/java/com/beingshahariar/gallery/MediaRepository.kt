package com.beingshahariar.gallery

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class MediaItem(val uri: Uri, val name: String, val folder: String, val video: Boolean, val date: Long, val expiry: Long, val modified: Long = 0L, val bytes: Long = 0L, val folderPath: String = folder) {
    val key get() = uri.toString()
    // Distinguish same-named folders across paths and storage volumes.
    val folderKey get() = (uri.pathSegments.firstOrNull() ?: "external") + ":" + folderPath
    val screenshot get() = !video && (folder.contains("screenshot", true) || name.contains("screenshot", true))
}
class MediaRepository(private val context: Context) {
    val prefs = context.getSharedPreferences("gallery", Context.MODE_PRIVATE)
    suspend fun load(trash: Boolean): List<MediaItem> = withContext(Dispatchers.IO) {
        val files = MediaStore.Files.getContentUri("external")
        val columns = arrayOf("_id", "_display_name", "relative_path", "media_type", "date_added", "date_expires", "volume_name", "datetaken", "date_modified", "_size")
        val args = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,3)")
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_added DESC")
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trash) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
        }
        val result = mutableListOf<MediaItem>()
        val coroutine=currentCoroutineContext()
        val queried=context.contentResolver.query(files, columns, args, null) ?: error("Media provider unavailable")
        queried.use { cursor ->
            while (cursor.moveToNext()) {
                coroutine.ensureActive()
                val video = cursor.getInt(3) == 3
                val volume = cursor.getString(6) ?: "external"
                val base = if (video) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
                result.add(MediaItem(ContentUris.withAppendedId(base, cursor.getLong(0)), cursor.getString(1) ?: "Untitled", cursor.getString(2)?.trim('/')?.substringAfterLast('/') ?: "Other", video, cursor.getLong(7).takeIf { it > 0L }?.div(1000L) ?: cursor.getLong(4), cursor.getLong(5), cursor.getLong(8), cursor.getLong(9), cursor.getString(2)?.trim('/') ?: "Other"))
            }
        }
        result.sortedByDescending { it.date }
    }
    fun getSet(key: String): Set<String> = prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
    fun putSet(key: String, values: Set<String>) { prefs.edit().putStringSet(key, values.toSet()).apply() }
    fun readMap(key: String): Map<String, Set<String>> = runCatching {
        val json = JSONObject(prefs.getString(key, "{}") ?: "{}")
        json.keys().asSequence().associateWith { name -> val array = json.getJSONArray(name); (0 until array.length()).map { array.getString(it) }.toSet() }
    }.getOrDefault(emptyMap())
    fun writeMap(key: String, map: Map<String, Set<String>>) {
        val json = JSONObject(); map.forEach { (name, ids) -> json.put(name, org.json.JSONArray(ids.toList())) }
        prefs.edit().putString(key, json.toString()).apply()
    }
}

package com.pageforge.pdf.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject

data class RecentDoc(
    val uri: String,
    val name: String,
    val pageCount: Int,
    val lastOpened: Long,
    val lastPage: Int = 0
)

/**
 * Small persisted state: recent documents, last reading position, and display
 * preferences. Uses SharedPreferences so it works without extra plumbing.
 */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("pageforge", Context.MODE_PRIVATE)

    var recent: List<RecentDoc>
        get() {
            val raw = sp.getString(KEY_RECENT, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<RecentDoc>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(
                        RecentDoc(
                            uri = o.optString("uri"),
                            name = o.optString("name"),
                            pageCount = o.optInt("pages"),
                            lastOpened = o.optLong("at"),
                            lastPage = o.optInt("page", 0)
                        )
                    )
                }
                out
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.take(MAX_RECENT).forEach { d ->
                arr.put(
                    JSONObject()
                        .put("uri", d.uri)
                        .put("name", d.name)
                        .put("pages", d.pageCount)
                        .put("at", d.lastOpened)
                        .put("page", d.lastPage)
                )
            }
            sp.edit().putString(KEY_RECENT, arr.toString()).apply()
        }

    fun touch(uri: Uri, name: String, pageCount: Int, page: Int = 0) {
        val list = recent.toMutableList()
        val key = uri.toString()
        val existing = list.firstOrNull { it.uri == key }
        list.removeAll { it.uri == key }
        list.add(
            0,
            RecentDoc(
                uri = key,
                name = name,
                pageCount = pageCount,
                lastOpened = System.currentTimeMillis(),
                lastPage = if (existing != null) page else page
            )
        )
        recent = list
    }

    fun removeRecent(uri: String) {
        recent = recent.filterNot { it.uri == uri }
    }

    fun clearRecent() {
        sp.edit().remove(KEY_RECENT).apply()
    }

    fun lastPageFor(uri: Uri): Int =
        recent.firstOrNull { it.uri == uri.toString() }?.lastPage ?: 0

    fun savePosition(uri: Uri, page: Int) {
        val list = recent.toMutableList()
        val idx = list.indexOfFirst { it.uri == uri.toString() }
        if (idx >= 0) {
            list[idx] = list[idx].copy(lastPage = page)
            recent = list
        }
    }

    var viewMode: String
        get() = sp.getString(KEY_VIEW_MODE, "SINGLE") ?: "SINGLE"
        set(v) = sp.edit().putString(KEY_VIEW_MODE, v).apply()

    var nightInvert: Boolean
        get() = sp.getBoolean(KEY_NIGHT, false)
        set(v) = sp.edit().putBoolean(KEY_NIGHT, v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean(KEY_SCREEN_ON, false)
        set(v) = sp.edit().putBoolean(KEY_SCREEN_ON, v).apply()

    companion object {
        private const val KEY_RECENT = "recent"
        private const val KEY_VIEW_MODE = "view_mode"
        private const val KEY_NIGHT = "night_invert"
        private const val KEY_SCREEN_ON = "keep_screen_on"
        private const val MAX_RECENT = 30
    }
}

object UriFiles {
    fun displayName(context: Context, uri: Uri): String {
        DocumentFile.fromSingleUri(context, uri)?.name?.let { return it }
        return uri.lastPathSegment ?: "document.pdf"
    }

    fun sizeOf(context: Context, uri: Uri): Long =
        DocumentFile.fromSingleUri(context, uri)?.length() ?: 0L
}

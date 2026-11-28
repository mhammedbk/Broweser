package com.mb.browser

import android.content.Context

data class BrowserEntry(val title: String, val url: String)

class BrowserStore(context: Context) {
    private val prefs = context.getSharedPreferences("mb_browser_store", Context.MODE_PRIVATE)

    var darkMode: Boolean
        get() = prefs.getBoolean("dark_mode", false)
        set(value) { prefs.edit().putBoolean("dark_mode", value).apply() }

    var searchEngine: String
        get() = prefs.getString("search_engine", "DuckDuckGo") ?: "DuckDuckGo"
        set(value) { prefs.edit().putString("search_engine", value).apply() }

    var downloadIds: List<Long>
        get() = prefs.getString("download_ids", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }
        set(value) { prefs.edit().putString("download_ids", value.joinToString(",")).apply() }

    val bookmarks: List<BrowserEntry>
        get() = decode("bookmarks")

    val history: List<BrowserEntry>
        get() = decode("history")

    fun addBookmark(title: String, url: String) {
        val entries = (listOf(BrowserEntry(title.ifBlank { url }, url)) + bookmarks.filterNot { it.url == url }).take(100)
        encode("bookmarks", entries)
    }

    fun removeBookmark(url: String) {
        encode("bookmarks", bookmarks.filterNot { it.url == url })
    }

    fun addHistory(title: String, url: String) {
        if (url.isBlank() || url == "about:blank") return
        val entries = (listOf(BrowserEntry(title.ifBlank { url }, url)) + history.filterNot { it.url == url }).take(100)
        encode("history", entries)
    }

    private fun decode(key: String): List<BrowserEntry> {
        return prefs.getString(key, "").orEmpty().split("\n").mapNotNull { line ->
            val split = line.split("|", limit = 2)
            if (split.size == 2 && split[1].isNotBlank()) BrowserEntry(split[0], split[1]) else null
        }
    }

    private fun encode(key: String, entries: List<BrowserEntry>) {
        val value = entries.joinToString("\n") { it.title.replace("|", " ") + "|" + it.url }
        prefs.edit().putString(key, value).apply()
    }
}

package com.mb.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.DownloadListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MBrowserScreen() }
    }
}

private data class DownloadRow(val id: Long, val name: String, val status: String, val progress: Int, val detail: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MBrowserScreen() {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    val prefs = remember { context.getSharedPreferences("mb_downloads", Context.MODE_PRIVATE) }
    var ids by remember { mutableStateOf(prefs.getString("ids", "")!!.split(",").mapNotNull { it.toLongOrNull() }) }
    var downloads by remember { mutableStateOf(emptyList<DownloadRow>()) }
    var showDownloads by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("https://www.google.com") }
    var currentUrl by remember { mutableStateOf(address) }
    var dark by remember { mutableStateOf(false) }
    var webView: WebView? by remember { mutableStateOf(null) }
    val colors = if (dark) darkColorScheme() else lightColorScheme()

    fun refreshDownloads() {
        val result = mutableListOf<DownloadRow>()
        ids.forEach { id ->
            val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            cursor?.use {
                if (it.moveToFirst()) {
                    val title = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "Download"
                    val statusCode = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val status = when (statusCode) {
                        DownloadManager.STATUS_PENDING -> "قيد الانتظار"
                        DownloadManager.STATUS_RUNNING -> "جارٍ التنزيل"
                        DownloadManager.STATUS_PAUSED -> "متوقف مؤقتاً"
                        DownloadManager.STATUS_SUCCESSFUL -> "مكتمل"
                        DownloadManager.STATUS_FAILED -> "فشل"
                        else -> "غير معروف"
                    }
                    val reasonIndex = it.getColumnIndex(DownloadManager.COLUMN_REASON)
                    val reason = if (reasonIndex >= 0 && (statusCode == DownloadManager.STATUS_FAILED || statusCode == DownloadManager.STATUS_PAUSED)) "الرمز: ${it.getInt(reasonIndex)}" else ""
                    val percent = if (total > 0) ((done * 100) / total).toInt() else 0
                    result += DownloadRow(id, title, status, percent, if (total > 0) "${formatBytes(done)} / ${formatBytes(total)} $reason" else reason)
                }
            }
        }
        downloads = result.reversed()
    }

    LaunchedEffect(ids, showDownloads) {
        while (true) {
            refreshDownloads()
            delay(1200)
        }
    }

    fun enqueueDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(filename)
                .setDescription("MB Browser")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            if (!mimeType.isNullOrBlank()) request.setMimeType(mimeType)
            if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            val id = manager.enqueue(request)
            ids = ids + id
            prefs.edit().putString("ids", ids.joinToString(",")).apply()
            showDownloads = true
        } catch (_: Exception) {
            address = "تعذر بدء التنزيل. تحقق من الرابط."
        }
    }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            topBar = {
                Column {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = address, onValueChange = { address = it }, modifier = Modifier.weight(1f),
                            singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                            placeholder = { Text("ابحث أو أدخل عنوان موقع") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { webView?.loadUrl(normalizeUrl(address)) })
                        )
                        IconButton(onClick = { dark = !dark }) { Text(if (dark) "☀" else "☾") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) { Icon(Icons.Default.ArrowBack, "رجوع") }
                        IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) { Icon(Icons.Default.ArrowForward, "تقدم") }
                        IconButton(onClick = { webView?.loadUrl("https://www.google.com"); address = "https://www.google.com" }) { Icon(Icons.Default.Home, "الرئيسية") }
                        IconButton(onClick = { webView?.reload() }) { Icon(Icons.Default.Refresh, "تحديث") }
                        IconButton(onClick = { showDownloads = !showDownloads }) { Icon(Icons.Default.Download, "التنزيلات") }
                    }
                }
            }
        ) { padding ->
            if (showDownloads) {
                DownloadList(downloads, onRefresh = { refreshDownloads() }, onCancel = { id ->
                    manager.remove(id)
                    ids = ids.filterNot { it == id }
                    prefs.edit().putString("ids", ids.joinToString(",")).apply()
                    refreshDownloads()
                }, modifier = Modifier.fillMaxSize().padding(padding))
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadsImagesAutomatically = true
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) { currentUrl = url; address = url }
                            }
                            setDownloadListener(DownloadListener { url, userAgent, disposition, mime, _ ->
                                enqueueDownload(url, userAgent, disposition, mime)
                            })
                            loadUrl(currentUrl)
                            webView = this
                        }
                    },
                    update = { webView = it }
                )
            }
        }
    }
}

@Composable
private fun DownloadList(items: List<DownloadRow>, onRefresh: () -> Unit, onCancel: (Long) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("مدير التنزيلات", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("تحديث") }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("لا توجد تنزيلات بعد") }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(item.status, style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(progress = { item.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.detail.ifBlank { "${item.progress}%" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { onCancel(item.id) }) { Text("إزالة") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    return String.format("%.1f MB", kb / 1024.0)
}

private fun normalizeUrl(input: String): String {
    val value = input.trim()
    if (value.isBlank()) return "https://www.google.com"
    return if (value.contains(" ") || !value.contains(".")) {
        "https://www.google.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
    } else if (value.startsWith("http://") || value.startsWith("https://")) value else "https://$value"
}

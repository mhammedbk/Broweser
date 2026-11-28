package com.mb.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MBrowserApp() }
    }
}

private data class DownloadItem(val id: Long, val name: String, val status: String, val progress: Int, val detail: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MBrowserApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { BrowserStore(context) }
    val manager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    var dark by remember { mutableStateOf(store.darkMode) }
    var home by remember { mutableStateOf(true) }
    var showDownloads by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("MB Browser") }
    var refreshKey by remember { mutableIntStateOf(0) }
    var downloads by remember { mutableStateOf(emptyList<DownloadItem>()) }
    var downloadIds by remember { mutableStateOf(store.downloadIds) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    val colors = if (dark) darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFF9CC7FF),
        surface = androidx.compose.ui.graphics.Color(0xFF151A22),
        background = androidx.compose.ui.graphics.Color(0xFF10141B)
    ) else lightColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFF245B9E),
        surface = androidx.compose.ui.graphics.Color(0xFFF9FAFC),
        background = androidx.compose.ui.graphics.Color(0xFFF3F6FA)
    )

    fun syncNavigation(view: WebView?) {
        canBack = view?.canGoBack() == true
        canForward = view?.canGoForward() == true
    }

    fun openAddress(raw: String) {
        val target = normalizeUrl(raw)
        if (target.isNotBlank()) {
            currentUrl = target
            address = target
            home = false
            showDownloads = false
            webView?.loadUrl(target)
        }
    }

    fun refreshDownloads() {
        val result = mutableListOf<DownloadItem>()
        downloadIds.forEach { id ->
            manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "Download"
                    val statusCode = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val status = when (statusCode) {
                        DownloadManager.STATUS_PENDING -> "بانتظار البدء"
                        DownloadManager.STATUS_RUNNING -> "جارٍ التنزيل"
                        DownloadManager.STATUS_PAUSED -> "متوقف مؤقتاً"
                        DownloadManager.STATUS_SUCCESSFUL -> "اكتمل التنزيل"
                        DownloadManager.STATUS_FAILED -> "فشل التنزيل"
                        else -> "غير معروف"
                    }
                    val percent = if (total > 0) (done * 100 / total).toInt() else 0
                    result += DownloadItem(id, name, status, percent, if (total > 0) "${formatBytes(done)} من ${formatBytes(total)}" else "")
                }
            }
        }
        downloads = result.reversed()
    }

    LaunchedEffect(showDownloads, downloadIds) {
        if (showDownloads) while (true) { refreshDownloads(); delay(1000) }
    }

    BackHandler(enabled = !home || showDownloads) {
        when {
            showDownloads -> showDownloads = false
            webView?.canGoBack() == true -> { webView?.goBack(); syncNavigation(webView) }
            else -> { home = true; currentUrl = ""; address = "" }
        }
    }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(13.dp), modifier = Modifier.size(38.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text("MB", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
                        }
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("ابحث أو اكتب عنوان موقع") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { openAddress(address) })
                        )
                        IconButton(onClick = { dark = !dark; store.darkMode = dark }) {
                            Text(if (dark) "☀" else "☾", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    if (!home && !showDownloads) {
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pageTitle, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = {
                                val url = currentUrl
                                if (url.isNotBlank()) store.addBookmark(pageTitle, url)
                            }) { Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)); Text("حفظ") }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(selected = home && !showDownloads, onClick = { home = true; showDownloads = false; address = ""; currentUrl = "" }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                    NavigationBarItem(selected = false, onClick = { if (canBack) { webView?.goBack(); syncNavigation(webView) } }, enabled = canBack, icon = { Icon(Icons.Default.ArrowBack, null) }, label = { Text("رجوع") })
                    NavigationBarItem(selected = false, onClick = { if (canForward) { webView?.goForward(); syncNavigation(webView) } }, enabled = canForward, icon = { Icon(Icons.Default.ArrowForward, null) }, label = { Text("تقدم") })
                    NavigationBarItem(selected = showDownloads, onClick = { showDownloads = true; home = false; refreshDownloads() }, icon = { Icon(Icons.Default.Download, null) }, label = { Text("التنزيلات") })
                    NavigationBarItem(selected = false, onClick = { webView?.reload(); refreshKey++ }, icon = { Icon(Icons.Default.Refresh, null) }, label = { Text("تحديث") })
                }
            }
        ) { padding ->
            when {
                showDownloads -> DownloadsScreen(downloads, onRemove = { id ->
                    manager.remove(id)
                    downloadIds = downloadIds.filterNot { it == id }
                    store.downloadIds = downloadIds
                    refreshDownloads()
                }, modifier = Modifier.fillMaxSize().padding(padding))
                home -> HomeScreen(
                    bookmarks = store.bookmarks,
                    history = store.history,
                    onSearch = ::openAddress,
                    onOpen = ::openAddress,
                    onRemoveBookmark = { store.removeBookmark(it) },
                    modifier = Modifier.fillMaxSize().padding(padding)
                )
                else -> key(refreshKey) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().padding(padding),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                webChromeClient = object : WebChromeClient() {
                                    override fun onReceivedTitle(view: WebView, title: String?) {
                                        pageTitle = title?.takeIf { it.isNotBlank() } ?: "MB Browser"
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String) {
                                        currentUrl = url
                                        address = url
                                        pageTitle = view.title ?: url
                                        store.addHistory(pageTitle, url)
                                        syncNavigation(view)
                                    }
                                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { syncNavigation(view) }
                                }
                                setDownloadListener { url, userAgent, disposition, mime, _ ->
                                    try {
                                        val filename = URLUtil.guessFileName(url, disposition, mime)
                                        val request = DownloadManager.Request(Uri.parse(url))
                                            .setTitle(filename)
                                            .setDescription("MB Browser")
                                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                            .setAllowedOverMetered(true)
                                            .setAllowedOverRoaming(false)
                                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                                        if (!mime.isNullOrBlank()) request.setMimeType(mime)
                                        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
                                        CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
                                        val id = manager.enqueue(request)
                                        downloadIds = downloadIds + id
                                        store.downloadIds = downloadIds
                                        showDownloads = true
                                    } catch (_: Exception) { }
                                }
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
}

@Composable
private fun DownloadsScreen(items: List<DownloadItem>, onRemove: (Long) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("مدير التنزيلات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("${items.size} عناصر في القائمة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text("لا توجد تنزيلات حتى الآن", style = MaterialTheme.typography.titleMedium)
                    Text("ستظهر الملفات التي تنزّلها من المواقع هنا", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.id }) { item ->
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { onRemove(item.id) }) { Text("إزالة") }
                        }
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { item.progress / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                        Spacer(Modifier.height(5.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.detail, style = MaterialTheme.typography.labelSmall)
                            Text("${item.progress}%", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun normalizeUrl(input: String): String {
    val value = input.trim()
    if (value.isBlank()) return ""
    val looksLikeUrl = value.startsWith("http://") || value.startsWith("https://") || (value.contains(".") && !value.contains(" "))
    return if (looksLikeUrl) {
        if (value.startsWith("http://") || value.startsWith("https://")) value else "https://$value"
    } else "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(value, "UTF-8")
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0)
    return String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

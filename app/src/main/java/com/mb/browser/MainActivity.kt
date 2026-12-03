package com.mb.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.UiModeManager
import android.view.View
import android.content.Context
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.mb.browser.downloads.DownloadTask
import com.mb.browser.downloads.SegmentedDownloadManager
import com.mb.browser.downloads.DownloadManagerRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 410)
        }
        setContent { MBrowserApp() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MBrowserApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { BrowserStore(context) }
    val downloader = remember { SegmentedDownloadManager(context.applicationContext).also { DownloadManagerRegistry.manager = it } }
    val tasks by downloader.tasks.collectAsState()
    var dark by remember { mutableStateOf(store.darkMode) }
    var home by remember { mutableStateOf(true) }
    var showDownloads by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var segmentSetting by remember { mutableIntStateOf(downloader.segmentCount) }
    var searchEngine by remember { mutableStateOf(store.searchEngine) }
    var address by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("MB Browser") }
    var downloads by remember { mutableStateOf(emptyList<DownloadTask>()) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFF9FC5FF), onPrimary = Color(0xFF062F5C),
        secondary = Color(0xFFB8C9E5), onSecondary = Color(0xFF23364D),
        tertiary = Color(0xFFD5B8FF), background = Color(0xFF0B1018),
        surface = Color(0xFF121A25), surfaceVariant = Color(0xFF202B39),
        onSurface = Color(0xFFE8EDF5), onSurfaceVariant = Color(0xFFB0BDCE),
        primaryContainer = Color(0xFF17365B), onPrimaryContainer = Color(0xFFD8E8FF),
        secondaryContainer = Color(0xFF29384A), onSecondaryContainer = Color(0xFFDCE7F5),
        outline = Color(0xFF526174)
    ) else lightColorScheme(
        primary = Color(0xFF245B9E), onPrimary = Color.White,
        secondary = Color(0xFF52677F), tertiary = Color(0xFF6550A4),
        background = Color(0xFFF3F6FB), surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFE8EEF6), onSurface = Color(0xFF172334),
        onSurfaceVariant = Color(0xFF586A80), primaryContainer = Color(0xFFDCEAFF),
        onPrimaryContainer = Color(0xFF102F52), secondaryContainer = Color(0xFFE3EAF3),
        onSecondaryContainer = Color(0xFF25384E), outline = Color(0xFF8493A5)
    )

    fun syncNavigation(view: WebView?) {
        val history = view?.copyBackForwardList()
        canBack = history != null && history.currentIndex > 0
        canForward = history != null && history.currentIndex >= 0 && history.currentIndex < history.size - 1
    }

    fun openAddress(raw: String) {
        val target = normalizeUrl(raw, searchEngine)
        if (target.isNotBlank()) {
            currentUrl = target
            address = target
            home = false
            showDownloads = false
            webView?.loadUrl(target)
        }
    }

    LaunchedEffect(downloader) {
        downloader.tasks.collectLatest { downloads = it }
    }

    BackHandler(enabled = !home || showDownloads) {
        when {
            showDownloads -> showDownloads = false
            webView?.canGoBack() == true -> { webView?.let { view -> view.post { if (view.canGoBack()) view.goBack(); view.postDelayed({ syncNavigation(view) }, 180) } } }
            else -> { home = true; currentUrl = ""; address = "" }
        }
    }

    MaterialTheme(colorScheme = colors) {
        androidx.compose.runtime.SideEffect {
            val window = (context as? Activity)?.window
            if (Build.VERSION.SDK_INT >= 31) {
                val uiMode = context.getSystemService(UiModeManager::class.java)
                uiMode?.setApplicationNightMode(if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
            }
            if (window != null) {
                window.statusBarColor = if (dark) android.graphics.Color.rgb(11, 16, 24) else android.graphics.Color.rgb(243, 246, 251)
                window.navigationBarColor = if (dark) android.graphics.Color.rgb(18, 26, 37) else android.graphics.Color.WHITE
                window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(42.dp)) {
                                Box(contentAlignment = Alignment.Center) { Text("MB", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium) }
                            }
                            OutlinedTextField(
                                value = address, onValueChange = { address = it }, modifier = Modifier.weight(1f),
                                singleLine = true, shape = RoundedCornerShape(20.dp),
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                trailingIcon = { IconButton(onClick = { if (currentUrl.isNotBlank()) webView?.reload() }) { Icon(Icons.Default.Refresh, "تحديث الصفحة") } },
                                placeholder = { Text("ابحث أو اكتب عنوان موقع") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { openAddress(address) })
                            )
                            IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "الإعدادات") }
                            IconButton(onClick = { dark = !dark; store.darkMode = dark }) {
                                Text(if (dark) "☀" else "☾", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        if (!home && !showDownloads) {
                            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(pageTitle, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { if (currentUrl.isNotBlank()) store.addBookmark(pageTitle, currentUrl) }) {
                                    Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp)); Text("حفظ")
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 8.dp) {
                        NavigationBarItem(selected = home && !showDownloads, onClick = { home = true; showDownloads = false; address = ""; currentUrl = "" }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                        NavigationBarItem(selected = false, onClick = { webView?.let { view -> view.post { if (view.canGoBack()) view.goBack(); view.postDelayed({ syncNavigation(view) }, 180) } } }, enabled = canBack, icon = { Icon(Icons.Default.ArrowBack, null) }, label = { Text("رجوع") })
                        NavigationBarItem(selected = false, onClick = { webView?.let { view -> view.post { if (view.canGoForward()) view.goForward(); view.postDelayed({ syncNavigation(view) }, 180) } } }, enabled = canForward, icon = { Icon(Icons.Default.ArrowForward, null) }, label = { Text("تقدم") })
                        NavigationBarItem(selected = showDownloads, onClick = { showDownloads = true; home = false }, icon = { Icon(Icons.Default.Download, null) }, label = { Text("التنزيلات") })
                    }
                }
            ) { padding ->
                when {
                    showDownloads -> DownloadsScreen(downloads, downloader, modifier = Modifier.fillMaxSize().padding(padding))
                    home -> HomeScreen(
                        bookmarks = store.bookmarks, history = store.history, onSearch = ::openAddress,
                        onOpen = ::openAddress, onRemoveBookmark = { store.removeBookmark(it) },
                        modifier = Modifier.fillMaxSize().padding(padding)
                    )
                    else -> AndroidView(
                        modifier = Modifier.fillMaxSize().padding(padding),
                        factory = { ctx ->
                            (webView ?: WebView(ctx)).apply {
                                setBackgroundColor(if (dark) android.graphics.Color.rgb(11, 16, 24) else android.graphics.Color.WHITE)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                applyWebDarkMode(this, dark)
                                webChromeClient = object : WebChromeClient() {
                                    override fun onReceivedTitle(view: WebView, title: String?) {
                                        pageTitle = title?.takeIf { it.isNotBlank() } ?: "MB Browser"
                                    }
                                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                                        syncNavigation(view)
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                        currentUrl = url
                                        address = url
                                        syncNavigation(view)
                                    }
                                    override fun onPageCommitVisible(view: WebView, url: String) {
                                        syncNavigation(view)
                                    }
                                    override fun onPageFinished(view: WebView, url: String) {
                                        currentUrl = url; address = url; pageTitle = view.title ?: url
                                        applyWebDarkMode(view, dark)
                                        store.addHistory(pageTitle, url)
                                        view.post { syncNavigation(view) }
                                    }
                                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                        currentUrl = url
                                        address = url
                                        view.post { syncNavigation(view) }
                                    }
                                }
                                setDownloadListener { url, userAgent, disposition, mime, _ ->
                                    val filename = URLUtil.guessFileName(url, disposition, mime)
                                    val cookie = CookieManager.getInstance().getCookie(url)
                                    downloader.start(url, filename, userAgent, cookie, currentUrl)
                                    showDownloads = true
                                }
                                if (url != currentUrl && currentUrl.isNotBlank()) loadUrl(currentUrl)
                                webView = this
                            }
                        },
                        update = { view ->
                            webView = view
                            view.setBackgroundColor(if (dark) android.graphics.Color.rgb(11, 16, 24) else android.graphics.Color.WHITE)
                            applyWebDarkMode(view, dark)
                        }
                    )
                }
            }
        }
        if (showSettings) AlertDialog(
            onDismissRequest = { showSettings = false }, title = { Text("إعدادات المتصفح") },
            text = { Column {
                Text("عدد أجزاء التحميل: $segmentSetting")
                Slider(value = segmentSetting.toFloat(), onValueChange = { segmentSetting = it.toInt().coerceIn(1, 16) }, valueRange = 1f..16f, steps = 14)
                Text("يُطبق التقسيم عندما يدعم الخادم التحميل المجزأ.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp)); Text("محرك البحث الافتراضي")
                listOf("Google", "Bing", "DuckDuckGo", "Yahoo", "Brave").forEach { engine ->
                    Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = searchEngine == engine, onClick = { searchEngine = engine }); Text(engine) }
                }
            } },
            confirmButton = { TextButton(onClick = { downloader.segmentCount = segmentSetting; store.searchEngine = searchEngine; showSettings = false }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun DownloadsScreen(items: List<DownloadTask>, manager: SegmentedDownloadManager, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
        Text("مدير التنزيلات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("تقسيم ذكي للملفات المدعومة مع دمج تلقائي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(10.dp))
                    Text("لا توجد تنزيلات حتى الآن", style = MaterialTheme.typography.titleMedium)
                    Text("ابدأ تنزيل ملف من أي موقع وسيظهر هنا", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.id }) { item ->
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(13.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.padding(11.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("${item.progress}%", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(progress = { item.progress / 100f }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape))
                        Spacer(Modifier.height(9.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${formatBytes(item.downloaded)} / ${formatBytes(item.total)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (item.speed > 0) "${formatBytes(item.speed)}/ث" else "—", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (item.status == "متوقف مؤقتاً" || item.status == "فشل التنزيل") TextButton(onClick = { manager.resume(item.id) }) { Text("استئناف") }
                            else if (item.status != "اكتمل التنزيل" && item.status != "أُلغي التنزيل") TextButton(onClick = { manager.pause(item.id) }) { Text("إيقاف مؤقت") }
                            if (item.status != "اكتمل التنزيل" && item.status != "أُلغي التنزيل") TextButton(onClick = { manager.cancel(item.id) }) { Text("إلغاء", color = MaterialTheme.colorScheme.error) }
                            else TextButton(onClick = { manager.cancel(item.id) }) { Text("إزالة") }
                        }
                        if (item.parts.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("تفاصيل الأجزاء (${item.parts.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            item.parts.forEach { part ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("الجزء ${part.index + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                                        Text("${part.progress}% · ${formatBytes(part.downloaded)} / ${formatBytes(part.total)} · ${if (part.speed > 0) formatBytes(part.speed) + "/ث" else "—"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    LinearProgressIndicator(progress = { part.progress / 100f }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                                }
                            }
                        }
                        if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        if (item.output.isNotBlank()) Text("حُفظ الملف في التنزيلات", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun applyWebDarkMode(view: WebView, dark: Boolean) {
    val settings = view.settings
    if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
        WebSettingsCompat.setForceDark(settings, if (dark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
            WebSettingsCompat.setForceDarkStrategy(
                settings,
                if (dark) WebSettingsCompat.DARK_STRATEGY_USER_AGENT_DARKENING_ONLY
                else WebSettingsCompat.DARK_STRATEGY_USER_AGENT_DARKENING_ONLY
            )
        }
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, dark)
    }
    view.setBackgroundColor(if (dark) android.graphics.Color.rgb(11, 16, 24) else android.graphics.Color.WHITE)
    // Leave site CSS untouched; use WebView native darkening and the app's night-mode signal.
}

private fun normalizeUrl(input: String, engine: String): String {
    val value = input.trim()
    if (value.isBlank()) return ""
    val looksLikeUrl = value.startsWith("http://") || value.startsWith("https://") || (value.contains(".") && !value.contains(" "))
    return if (looksLikeUrl) {
        if (value.startsWith("http://") || value.startsWith("https://")) value else "https://$value"
    } else {
        val q = java.net.URLEncoder.encode(value, "UTF-8")
        val base = when (engine) { "Google" -> "https://www.google.com/search?q="; "Bing" -> "https://www.bing.com/search?q="; "Yahoo" -> "https://search.yahoo.com/search?p="; "Brave" -> "https://search.brave.com/search?q="; else -> "https://duckduckgo.com/?q=" }
        base + q
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0)
    return String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

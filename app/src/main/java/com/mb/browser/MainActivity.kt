package com.mb.browser

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MBrowserScreen() }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MBrowserScreen() {
    var address by remember { mutableStateOf("https://www.google.com") }
    var currentUrl by remember { mutableStateOf(address) }
    var dark by remember { mutableStateOf(false) }
    var webView: WebView? by remember { mutableStateOf(null) }
    val colors = if (dark) darkColorScheme() else lightColorScheme()

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            topBar = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("ابحث أو أدخل عنوان موقع") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { webView?.loadUrl(normalizeUrl(address)) })
                        )
                        IconButton(onClick = { dark = !dark }) { Text(if (dark) "☀" else "☾") }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IconButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "رجوع")
                        }
                        IconButton(onClick = { if (webView?.canGoForward() == true) webView?.goForward() }) {
                            Icon(Icons.Default.ArrowForward, contentDescription = "تقدم")
                        }
                        IconButton(onClick = { webView?.loadUrl("https://www.google.com"); address = "https://www.google.com" }) {
                            Icon(Icons.Default.Home, contentDescription = "الرئيسية")
                        }
                        IconButton(onClick = { webView?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                        }
                    }
                }
            }
        ) { padding ->
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(padding),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                currentUrl = url
                                address = url
                            }
                        }
                        loadUrl(currentUrl)
                        webView = this
                    }
                },
                update = { view -> webView = view }
            )
        }
    }
}

private fun normalizeUrl(input: String): String {
    val value = input.trim()
    if (value.isBlank()) return "https://www.google.com"
    return if (value.contains(" ") || !value.contains(".")) {
        "https://www.google.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
    } else if (value.startsWith("http://") || value.startsWith("https://")) value
    else "https://$value"
}

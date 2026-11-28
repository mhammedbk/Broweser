package com.mb.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    bookmarks: List<BrowserEntry>,
    history: List<BrowserEntry>,
    onSearch: (String) -> Unit,
    onOpen: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier.padding(horizontal = 18.dp), contentPadding = PaddingValues(top = 24.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Column {
                Text("تصفّح براحتك", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("كل ما تحتاجه، في مكان واحد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Icon(Icons.Default.Language, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("ابدأ البحث", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("اكتب كلمة للبحث أو عنوان الموقع في شريط العنوان بالأعلى.", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = { onSearch("https://duckduckgo.com") }) {
                        Icon(Icons.Default.Search, null); Spacer(Modifier.width(6.dp)); Text("فتح محرك البحث")
                    }
                }
            }
        }
        item {
            Text("اختصارات سريعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("YouTube" to "https://m.youtube.com", "Wikipedia" to "https://www.wikipedia.org", "DuckDuckGo" to "https://duckduckgo.com").forEach { (label, url) ->
                    ElevatedButton(onClick = { onOpen(url) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("المفضلة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (bookmarks.isEmpty()) item { EmptyHint("المواقع التي تحفظها ستظهر هنا") }
        else items(bookmarks, key = { "b" + it.url }) { entry ->
            EntryRow(entry, onClick = { onOpen(entry.url) }, trailing = { IconButton(onClick = { onRemoveBookmark(entry.url) }) { Icon(Icons.Default.DeleteOutline, "حذف") } })
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("آخر المواقع", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (history.isEmpty()) item { EmptyHint("سجل التصفح سيظهر هنا بعد زيارة المواقع") }
        else items(history.take(8), key = { "h" + it.url }) { entry -> EntryRow(entry, onClick = { onOpen(entry.url) }) }
    }
}

@Composable
private fun EntryRow(entry: BrowserEntry, onClick: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Icon(Icons.Default.Language, null, modifier = Modifier.padding(9.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entry.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun EmptyHint(message: String) {
    Text(message, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

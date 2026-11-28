package com.mb.browser.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class DownloadPart(val index: Int, val downloaded: Long, val total: Long, val speed: Long = 0L) {
    val progress: Int get() = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
}

data class DownloadTask(
    val id: String,
    val name: String,
    val status: String,
    val progress: Int,
    val downloaded: Long,
    val total: Long,
    val speed: Long,
    val detail: String = "",
    val output: String = "",
    val parts: List<DownloadPart> = emptyList()
)

class SegmentedDownloadManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = mutableTasks.asStateFlow()
    private val jobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val paused = ConcurrentHashMap.newKeySet<String>()
    private val requests = ConcurrentHashMap<String, List<String?>>()
    private val prefs = context.getSharedPreferences("mb_download_settings", Context.MODE_PRIVATE)
    var segmentCount: Int
        get() = prefs.getInt("segment_count", 4).coerceIn(1, 16)
        set(value) { prefs.edit().putInt("segment_count", value.coerceIn(1, 16)).apply() }

    fun start(url: String, name: String, userAgent: String?, cookie: String?, referer: String?) {
        val id = UUID.randomUUID().toString()
        requests[id] = listOf(url, name, userAgent, cookie, referer)
        update(DownloadTask(id, name, "يتم تجهيز التنزيل…", 0, 0, 0, 0))
        launchTask(id)
    }

    private fun launchTask(id: String) {
        if (jobs.containsKey(id)) return
        val args = requests[id] ?: return
        val job = scope.launch {
            val dir = File(context.cacheDir, "mb_parts/$id")
            try {
                dir.mkdirs()
                runDownload(id, args[0]!!, args[1]!!, args[2], args[3], args[4], dir)
            } catch (cancelled: CancellationException) {
                if (paused.contains(id)) updateById(id) { it.copy(status = "متوقف مؤقتاً", speed = 0L) }
                else updateById(id) { it.copy(status = "أُلغي التنزيل", speed = 0L) }
                throw cancelled
            } catch (error: Exception) {
                updateById(id) { it.copy(status = "فشل التنزيل", detail = error.message ?: "تعذر إكمال الملف", speed = 0L) }
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
    }

    fun pause(id: String) {
        if (jobs.containsKey(id)) { paused.add(id); jobs[id]?.cancel() }
    }

    fun resume(id: String) {
        if (requests.containsKey(id) && !jobs.containsKey(id)) {
            paused.remove(id)
            updateById(id) { it.copy(status = "جارٍ الاستئناف", detail = "", speed = 0L) }
            launchTask(id)
        }
    }

    fun cancel(id: String) {
        paused.remove(id)
        jobs[id]?.cancel()
        jobs.remove(id)
        requests.remove(id)
        File(context.cacheDir, "mb_parts/$id").deleteRecursively()
        DownloadNotification.remove(context, id)
        mutableTasks.value = mutableTasks.value.filterNot { it.id == id }
    }

    private suspend fun runDownload(
        id: String, url: String, name: String, userAgent: String?, cookie: String?, referer: String?, partsDir: File
    ) {
        val taskContext = currentCoroutineContext()
        val probe = request(url, userAgent, cookie, referer).apply {
            requestMethod = "GET"
            setRequestProperty("Range", "bytes=0-0")
        }
        val rangeSupported: Boolean
        val total: Long
        var responseDisposition = ""
        var responseMime = ""
        try {
            val code = probe.responseCode
            responseDisposition = probe.getHeaderField("Content-Disposition").orEmpty()
            responseMime = probe.contentType.orEmpty()
            val contentRange = probe.getHeaderField("Content-Range")
            rangeSupported = code == HttpURLConnection.HTTP_PARTIAL && !contentRange.isNullOrBlank()
            total = if (rangeSupported) contentRange.substringAfterLast('/').toLongOrNull() ?: -1L
                    else probe.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            if (rangeSupported) {
                probe.inputStream.use { it.read() }
            } else {
                probe.disconnect()
            }
        } finally {
            probe.disconnect()
        }
        val resolvedName = resolveDownloadName(name, url, responseDisposition, responseMime)
        updateById(id) { it.copy(name = resolvedName) }
        val existingCount = if (rangeSupported && total >= 2L * 1024L * 1024L) segmentCount else 1
        val existingBytes = (0 until existingCount).sumOf { File(partsDir, "part_$it").length() }
        val downloaded = AtomicLong(existingBytes)
        val lastBytes = AtomicLong(0L)
        val lastTime = AtomicLong(System.currentTimeMillis())
        val partSnapshots = ConcurrentHashMap<Int, DownloadPart>()
        val partLastBytes = ConcurrentHashMap<Int, Long>()
        val partLastTime = ConcurrentHashMap<Int, Long>()
        fun report(status: String, partIndex: Int = -1, partBytes: Long = 0L, partTotal: Long = 0L) {
            val now = System.currentTimeMillis()
            val bytes = downloaded.get()
            val elapsed = (now - lastTime.get()).coerceAtLeast(1L)
            if (elapsed >= 350L) {
                val previous = lastBytes.getAndSet(bytes)
                val previousTime = lastTime.getAndSet(now)
                val speed = ((bytes - previous).coerceAtLeast(0L) * 1000L) / (now - previousTime).coerceAtLeast(1L)
                val percent = if (total > 0L) ((bytes * 100L) / total).toInt().coerceIn(0, 100) else 0
                if (partIndex >= 0) {
                    val previousPartBytes = partLastBytes.put(partIndex, partBytes) ?: partBytes
                    val previousPartTime = partLastTime.put(partIndex, now) ?: now
                    val partSpeed = ((partBytes - previousPartBytes).coerceAtLeast(0L) * 1000L) / (now - previousPartTime).coerceAtLeast(1L)
                    partSnapshots[partIndex] = DownloadPart(partIndex, partBytes, partTotal, partSpeed)
                }
                updateById(id) { it.copy(status = status, progress = percent, downloaded = bytes, total = total, speed = speed, parts = partSnapshots.values.sortedBy { p -> p.index }) }
            }
        }
        val segmentCount = if (rangeSupported && total >= 2L * 1024L * 1024L) this.segmentCount else 1
        for (index in 0 until segmentCount) {
            val partTotal = if (segmentCount == 1) total.coerceAtLeast(0L) else {
                val size = (total + segmentCount - 1) / segmentCount
                (minOf(total - 1L, (index + 1) * size - 1L) - index * size + 1L).coerceAtLeast(0L)
            }
            partSnapshots[index] = DownloadPart(index, File(partsDir, "part_$index").length(), partTotal)
        }
        updateById(id) { it.copy(status = if (segmentCount > 1) "جارٍ التنزيل عبر $segmentCount أجزاء" else "جارٍ التنزيل", total = total.coerceAtLeast(0L), parts = partSnapshots.values.sortedBy { p -> p.index }) }
        if (segmentCount > 1) {
            val segmentSize = (total + segmentCount - 1) / segmentCount
            coroutineScope {
            (0 until segmentCount).map { index ->
                async {
                    val start = index * segmentSize
                    val end = minOf(total - 1L, start + segmentSize - 1L)
                    val part = File(partsDir, "part_$index")
                    val offset = part.length()
                    if (offset >= end - start + 1L) return@async
                    val connection = request(url, userAgent, cookie, referer).apply {
                        setRequestProperty("Range", "bytes=${start + offset}-$end")
                    }
                    try {
                        if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) {
                            throw IllegalStateException("الخادم رفض تقسيم الملف؛ أعد المحاولة بتنزيل عادي")
                        }
                        connection.inputStream.use { input ->
                            java.io.FileOutputStream(part, offset > 0L).buffered().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var count: Int
                                while (input.read(buffer).also { count = it } != -1) {
                                    taskContext.ensureActive()
                                    output.write(buffer, 0, count)
                                    downloaded.addAndGet(count.toLong())
                                    report("جارٍ تنزيل الجزء ${index + 1}/$segmentCount", index, part.length(), end - start + 1L)
                                }
                            }
                        }
                        val expected = end - start + 1L
                        if (part.length() != expected) throw IllegalStateException("لم يكتمل أحد أجزاء الملف")
                        partSnapshots[index] = DownloadPart(index, part.length(), expected, 0L)
                        updateById(id) { it.copy(parts = partSnapshots.values.sortedBy { p -> p.index }) }
                    } finally { connection.disconnect() }
                }
            }.awaitAll()
            }
        } else {
            val singlePart = File(partsDir, "part_0")
            val offset = if (rangeSupported) singlePart.length() else 0L
            if (!rangeSupported && singlePart.exists()) singlePart.delete()
            val connection = request(url, userAgent, cookie, referer)
            if (rangeSupported) connection.setRequestProperty("Range", "bytes=$offset-${total - 1L}")
            try {
                val responseCode = connection.responseCode
                if (rangeSupported && responseCode != HttpURLConnection.HTTP_PARTIAL) throw IllegalStateException("الخادم لم يسمح باستكمال التنزيل؛ ألغِ المهمة وابدأها من جديد")
                if (!rangeSupported && responseCode !in 200..299) throw IllegalStateException("استجابة الخادم: $responseCode")
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(singlePart, offset > 0L).buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var count: Int
                        while (input.read(buffer).also { count = it } != -1) {
                            taskContext.ensureActive()
                            output.write(buffer, 0, count)
                            downloaded.addAndGet(count.toLong())
                            report("جارٍ التنزيل", 0, singlePart.length(), total.coerceAtLeast(0L))
                        }
                    }
                }
                partSnapshots[0] = DownloadPart(0, singlePart.length(), total.coerceAtLeast(0L), 0L)
                updateById(id) { it.copy(parts = partSnapshots.values.sortedBy { p -> p.index }) }
            } finally { connection.disconnect() }
        }
        if (total > 0L && downloaded.get() != total) throw IllegalStateException("حجم الملف المستلم لا يطابق الحجم المعلن")
        val finalFile = saveMergedFile(resolvedName, partsDir, segmentCount)
        val finalSize = downloaded.get()
        updateById(id) { it.copy(status = "اكتمل التنزيل", progress = 100, downloaded = finalSize, total = finalSize, speed = 0L, output = finalFile, parts = it.parts.map { p -> p.copy(downloaded = p.total, speed = 0L) }) }
    }

    private fun resolveDownloadName(original: String, url: String, disposition: String, contentType: String): String {
        val headerName = Regex("filename\\*?=(?:UTF-8''|utf-8'')?([^;]+)", RegexOption.IGNORE_CASE)
            .find(disposition)?.groupValues?.getOrNull(1)?.trim()?.trim('"')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        val urlName = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.contains('.') && !it.endsWith('.') }
        val guessed = android.webkit.URLUtil.guessFileName(url, disposition, contentType)
        var candidate = headerName?.takeIf { it.isNotBlank() } ?: guessed
        if (candidate.isBlank() || candidate.substringAfterLast('.', "").equals("bin", true)) candidate = urlName ?: original
        val extension = candidate.substringAfterLast('.', "").lowercase()
        val mimeExtension = MimeTypeMap.getSingleton().getExtensionFromMimeType(contentType.substringBefore(';').trim())
        if (extension.isBlank() && !mimeExtension.isNullOrBlank()) candidate += ".$mimeExtension"
        if (extension.equals("bin", true) && !mimeExtension.isNullOrBlank() && mimeExtension != "bin") {
            candidate = candidate.substringBeforeLast('.') + ".$mimeExtension"
        }
        if (candidate.substringAfterLast('.', "").equals("bin", true) && !urlName.isNullOrBlank()) candidate = urlName
        return candidate.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }
    }

    private fun request(url: String, userAgent: String?, cookie: String?, referer: String?): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: "MB Browser Android")
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }
    }

    private suspend fun saveMergedFile(name: String, partsDir: File, count: Int): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                val extension = name.substringAfterLast(".", "").lowercase()
                val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MB Browser")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء ملف في مجلد التنزيلات")
            try {
                context.contentResolver.openOutputStream(uri, "w")!!.buffered().use { output ->
                    for (index in 0 until count) File(partsDir, "part_$index").inputStream().buffered().use { it.copyTo(output) }
                }
                val complete = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                context.contentResolver.update(uri, complete, null, null)
                uri.toString()
            } catch (error: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw error
            }
        } else {
            val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val output = File(directory, name)
            output.outputStream().buffered().use { stream ->
                for (index in 0 until count) File(partsDir, "part_$index").inputStream().buffered().use { it.copyTo(stream) }
            }
            output.absolutePath
        }
    }

    private fun update(task: DownloadTask) {
        mutableTasks.value = listOf(task) + mutableTasks.value
        DownloadNotification.show(context, task)
    }

    private fun updateById(id: String, transform: (DownloadTask) -> DownloadTask) {
        var changed: DownloadTask? = null
        mutableTasks.value = mutableTasks.value.map { if (it.id == id) transform(it).also { updated -> changed = updated } else it }
        changed?.let { DownloadNotification.show(context, it) }
    }

    fun close() { scope.cancel() }
}

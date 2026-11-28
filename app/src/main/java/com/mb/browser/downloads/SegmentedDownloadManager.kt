package com.mb.browser.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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

data class DownloadTask(
    val id: String,
    val name: String,
    val status: String,
    val progress: Int,
    val downloaded: Long,
    val total: Long,
    val speed: Long,
    val detail: String = "",
    val output: String = ""
)

class SegmentedDownloadManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = mutableTasks.asStateFlow()
    private val jobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    fun start(url: String, name: String, userAgent: String?, cookie: String?, referer: String?) {
        val id = UUID.randomUUID().toString()
        update(DownloadTask(id, name, "يتم تجهيز التنزيل…", 0, 0, 0, 0))
        val job = scope.launch {
            val partsDir = File(context.cacheDir, "mb_parts/$id")
            try {
                partsDir.mkdirs()
                runDownload(id, url, name, userAgent, cookie, referer, partsDir)
            } catch (cancelled: CancellationException) {
                updateById(id) { it.copy(status = "تم إيقاف التنزيل", speed = 0L) }
                throw cancelled
            } catch (error: Exception) {
                updateById(id) { it.copy(status = "فشل التنزيل", detail = error.message ?: "تعذر إكمال الملف", speed = 0L) }
            } finally {
                jobs.remove(id)
                partsDir.deleteRecursively()
            }
        }
        jobs[id] = job
    }

    fun cancel(id: String) { jobs[id]?.cancel() }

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
        try {
            val code = probe.responseCode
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
        val downloaded = AtomicLong(0L)
        val lastBytes = AtomicLong(0L)
        val lastTime = AtomicLong(System.currentTimeMillis())
        fun report(status: String) {
            val now = System.currentTimeMillis()
            val bytes = downloaded.get()
            val elapsed = (now - lastTime.get()).coerceAtLeast(1L)
            if (elapsed >= 350L) {
                val previous = lastBytes.getAndSet(bytes)
                val previousTime = lastTime.getAndSet(now)
                val speed = ((bytes - previous).coerceAtLeast(0L) * 1000L) / (now - previousTime).coerceAtLeast(1L)
                val percent = if (total > 0L) ((bytes * 100L) / total).toInt().coerceIn(0, 100) else 0
                updateById(id) { it.copy(status = status, progress = percent, downloaded = bytes, total = total, speed = speed) }
            }
        }
        val segmentCount = if (rangeSupported && total >= 2L * 1024L * 1024L) 4 else 1
        updateById(id) { it.copy(status = if (segmentCount > 1) "جارٍ التنزيل عبر $segmentCount أجزاء" else "جارٍ التنزيل", total = total.coerceAtLeast(0L)) }
        if (segmentCount > 1) {
            val segmentSize = (total + segmentCount - 1) / segmentCount
            coroutineScope {
            (0 until segmentCount).map { index ->
                async {
                    val start = index * segmentSize
                    val end = minOf(total - 1L, start + segmentSize - 1L)
                    val part = File(partsDir, "part_$index")
                    val connection = request(url, userAgent, cookie, referer).apply {
                        setRequestProperty("Range", "bytes=$start-$end")
                    }
                    try {
                        if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) {
                            throw IllegalStateException("الخادم رفض تقسيم الملف؛ أعد المحاولة بتنزيل عادي")
                        }
                        connection.inputStream.use { input ->
                            part.outputStream().buffered().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var count: Int
                                while (input.read(buffer).also { count = it } != -1) {
                                    taskContext.ensureActive()
                                    output.write(buffer, 0, count)
                                    downloaded.addAndGet(count.toLong())
                                    report("جارٍ تنزيل الجزء ${index + 1}/$segmentCount")
                                }
                            }
                        }
                        val expected = end - start + 1L
                        if (part.length() != expected) throw IllegalStateException("لم يكتمل أحد أجزاء الملف")
                    } finally { connection.disconnect() }
                }
            }.awaitAll()
            }
        } else {
            val connection = request(url, userAgent, cookie, referer)
            try {
                if (connection.responseCode !in 200..299) throw IllegalStateException("استجابة الخادم: ${connection.responseCode}")
                connection.inputStream.use { input ->
                    File(partsDir, "part_0").outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var count: Int
                        while (input.read(buffer).also { count = it } != -1) {
                            taskContext.ensureActive()
                            output.write(buffer, 0, count)
                            downloaded.addAndGet(count.toLong())
                            report("جارٍ التنزيل")
                        }
                    }
                }
            } finally { connection.disconnect() }
        }
        if (total > 0L && downloaded.get() != total) throw IllegalStateException("حجم الملف المستلم لا يطابق الحجم المعلن")
        val finalFile = saveMergedFile(name, partsDir, segmentCount)
        val finalSize = downloaded.get()
        updateById(id) { it.copy(status = "اكتمل التنزيل", progress = 100, downloaded = finalSize, total = finalSize, speed = 0L, output = finalFile) }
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
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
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
    }

    private fun updateById(id: String, transform: (DownloadTask) -> DownloadTask) {
        mutableTasks.value = mutableTasks.value.map { if (it.id == id) transform(it) else it }
    }

    fun close() { scope.cancel() }
}

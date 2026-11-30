package dev.nagi.app.ui.post

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.nagi.app.data.NagiHttp
import dev.nagi.app.data.VIDEO_CACHE_DIR
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal const val MAX_VIDEO_CACHE_BYTES = 50L * 1024 * 1024
internal const val MAX_INLINE_VIDEO_PREVIEW_BYTES = 8L * 1024 * 1024
internal const val MAX_VIDEO_CACHE_DIR_BYTES = 100L * 1024 * 1024
private const val MAX_THUMBNAIL_DIMENSION_PX = 1080
private const val STALE_TEMP_FILE_AGE_MS = 5 * 60 * 1000L

private val playableVideoExtensions = listOf(".mp4", ".m4v", ".webm")

/** Returns true when [url] is an HTTP(S) direct video file suitable for native MediaPlayer playback. */
internal fun isInAppPlayableVideoUrl(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    if (parsed.scheme != "https" && parsed.scheme != "http") return false
    val path = parsed.encodedPath.lowercase(Locale.ROOT)
    return playableVideoExtensions.any { path.endsWith(it) }
}

/** Returns true when [url] uses NGA's animated-GIF-as-MP4 `.gif.mp4` naming convention. */
internal fun isGifMp4Url(url: String): Boolean =
    url.substringBefore('?').substringBefore('#').endsWith(".gif.mp4", ignoreCase = true)

internal fun videoFormatForUrl(url: String): Pair<String, String> {
    val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
    return when {
        clean.endsWith(".webm") -> "video/webm" to "webm"
        clean.endsWith(".m4v") -> "video/x-m4v" to "m4v"
        else -> "video/mp4" to "mp4"
    }
}

internal fun formatVideoDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}

internal data class LocalVideoMeta(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val hasAudio: Boolean,
)

internal data class VideoPreviewEntry(
    val meta: LocalVideoMeta?,
    val thumbnail: ImageBitmap?,
)

internal sealed interface VideoCacheResult {
    data class Ready(val file: File, val resolvedUrl: String) : VideoCacheResult
    data class Failed(val reason: String, val tooLarge: Boolean = false) : VideoCacheResult
}

internal object VideoCache {
    private class InFlightDownload(
        val maxBytes: Long,
        val listeners: CopyOnWriteArraySet<(Long, Long?) -> Unit> = CopyOnWriteArraySet(),
    ) {
        var waiters: Int = 0
        lateinit var deferred: Deferred<VideoCacheResult>
    }

    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mapLock = Any()
    private val pruneLock = Any()
    private val inFlight = HashMap<String, InFlightDownload>()
    private val thumbnailCache = LruCache<String, VideoPreviewEntry>(32)

    fun cacheDir(context: Context): File = File(context.cacheDir, VIDEO_CACHE_DIR).apply { mkdirs() }

    suspend fun peekCachedFileAsync(context: Context, url: String): Pair<File, String>? =
        withContext(Dispatchers.IO) { peekCachedFile(context, url) }

    fun peekCachedFile(context: Context, url: String): Pair<File, String>? {
        val dir = File(context.cacheDir, VIDEO_CACHE_DIR)
        if (!dir.isDirectory) return null
        for (candidate in imageFallbackCandidates(url)) {
            val file = targetFileForUrl(dir, candidate)
            if (file.isFile && file.length() > 0L) {
                return file to candidate
            }
        }
        return null
    }

    fun peekPreview(url: String): VideoPreviewEntry? = thumbnailCache.get(url)

    fun clearMemoryCache() {
        thumbnailCache.evictAll()
    }

    suspend fun getOrFetch(
        context: Context,
        url: String,
        maxBytes: Long = MAX_VIDEO_CACHE_BYTES,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): VideoCacheResult {
        val hit = withContext(Dispatchers.IO) {
            peekCachedFile(context, url)?.also { (file, _) ->
                runCatching { file.setLastModified(System.currentTimeMillis()) }
            }
        }
        if (hit != null) {
            return VideoCacheResult.Ready(hit.first, hit.second)
        }

        while (true) {
            val entry = synchronized(mapLock) {
                val existing = inFlight[url]
                if (existing != null) {
                    existing.waiters++
                    existing.listeners += onProgress
                    existing
                } else {
                    val created = InFlightDownload(maxBytes = maxBytes).apply {
                        waiters = 1
                        listeners += onProgress
                    }
                    created.deferred = cacheScope.async {
                        try {
                            fetchAcrossCandidates(
                                context = context.applicationContext,
                                url = url,
                                maxBytes = maxBytes,
                                job = coroutineContext[Job],
                            ) { bytes, total ->
                                created.listeners.forEach { listener -> listener(bytes, total) }
                            }
                        } finally {
                            synchronized(mapLock) {
                                if (inFlight[url] === created) {
                                    inFlight.remove(url)
                                }
                            }
                        }
                    }
                    inFlight[url] = created
                    created
                }
            }

            var cancelled = false
            val result = try {
                entry.deferred.await()
            } catch (cancel: CancellationException) {
                cancelled = true
                throw cancel
            } finally {
                entry.listeners -= onProgress
                var shouldCancel = false
                synchronized(mapLock) {
                    entry.waiters--
                    if (cancelled && entry.waiters <= 0) {
                        if (inFlight[url] === entry) inFlight.remove(url)
                        shouldCancel = true
                    }
                }
                if (shouldCancel) {
                    entry.deferred.cancel()
                }
            }

            // If an inline preview download hit its tighter limit while the viewer requested a larger one, retry once.
            if (result is VideoCacheResult.Failed && result.tooLarge && entry.maxBytes < maxBytes) {
                continue
            }
            return result
        }
    }

    suspend fun readMetaAndThumbnail(url: String, file: File): VideoPreviewEntry = withContext(Dispatchers.IO) {
        thumbnailCache.get(url)?.let { return@withContext it }
        val entry = extractLocalVideoPreview(file)
        if (entry.meta != null || entry.thumbnail != null) {
            thumbnailCache.put(url, entry)
        }
        entry
    }

    private fun fetchAcrossCandidates(
        context: Context,
        url: String,
        maxBytes: Long,
        job: Job?,
        onProgress: (Long, Long?) -> Unit,
    ): VideoCacheResult {
        val dir = cacheDir(context)
        val candidates = imageFallbackCandidates(url)
        var lastError = "不支持的视频链接"
        var lastTooLarge = false
        for ((index, candidate) in candidates.withIndex()) {
            val parsed = candidate.toHttpUrlOrNull() ?: continue
            if (parsed.scheme != "https" && parsed.scheme != "http") continue
            val existing = targetFileForUrl(dir, candidate)
            if (existing.isFile && existing.length() in 1L..maxBytes) {
                runCatching { existing.setLastModified(System.currentTimeMillis()) }
                return VideoCacheResult.Ready(existing, candidate)
            }

            val tmpFile = File(dir, "${sha256Hex(candidate)}.${System.nanoTime()}.tmp")
            var activeCall: Call? = null
            val cancelHandle = job?.invokeOnCompletion { cause ->
                if (cause != null) activeCall?.cancel()
            }
            try {
                val request = Request.Builder().url(parsed).build()
                val call = NagiHttp.client.newCall(request)
                activeCall = call
                if (job?.isCancelled == true) {
                    call.cancel()
                    throw CancellationException("Video fetch cancelled")
                }
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = "HTTP ${response.code}"
                        if (index + 1 < candidates.size) return@use
                        return VideoCacheResult.Failed(lastError)
                    }
                    val body = response.body ?: return VideoCacheResult.Failed("视频内容为空")
                    val contentLength = body.contentLength()
                    if (contentLength > maxBytes) {
                        lastTooLarge = true
                        return VideoCacheResult.Failed("视频体积超出缓存限制", tooLarge = true)
                    }
                    val totalExpected = contentLength.takeIf { it > 0L }
                    var downloaded = 0L
                    tmpFile.outputStream().use { output ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                if (job?.isCancelled == true) throw CancellationException("Video fetch cancelled")
                                val read = input.read(buf)
                                if (read <= 0) break
                                downloaded += read
                                if (downloaded > maxBytes) {
                                    throw VideoTooLargeException()
                                }
                                output.write(buf, 0, read)
                                onProgress(downloaded, totalExpected)
                            }
                        }
                    }
                    if (downloaded <= 0L) {
                        tmpFile.delete()
                        return VideoCacheResult.Failed("视频内容为空")
                    }
                    val target = targetFileForUrl(dir, candidate)
                    synchronized(pruneLock) {
                        if (target.exists()) target.delete()
                        if (!tmpFile.renameTo(target)) {
                            tmpFile.copyTo(target, overwrite = true)
                            tmpFile.delete()
                        }
                        runCatching { target.setLastModified(System.currentTimeMillis()) }
                        pruneCacheDir(dir, keepFile = target)
                    }
                    return VideoCacheResult.Ready(target, candidate)
                }
            } catch (cancel: CancellationException) {
                tmpFile.delete()
                throw cancel
            } catch (_: VideoTooLargeException) {
                tmpFile.delete()
                return VideoCacheResult.Failed("视频体积超出缓存限制", tooLarge = true)
            } catch (error: IOException) {
                tmpFile.delete()
                if (job?.isCancelled == true) throw CancellationException("Video fetch cancelled")
                lastError = error.message?.takeIf { it.isNotBlank() } ?: "网络异常"
            } catch (_: Exception) {
                tmpFile.delete()
                lastError = "视频加载失败"
            } finally {
                cancelHandle?.dispose()
                if (tmpFile.exists()) tmpFile.delete()
            }
        }
        return VideoCacheResult.Failed(lastError, tooLarge = lastTooLarge)
    }

    private class VideoTooLargeException : IOException("Video exceeds limit")
}

internal fun targetFileForUrl(dir: File, url: String): File {
    val (_, ext) = videoFormatForUrl(url)
    return File(dir, "${sha256Hex(url)}.$ext")
}

internal fun pruneCacheDir(
    dir: File,
    keepFile: File? = null,
    maxTotalBytes: Long = MAX_VIDEO_CACHE_DIR_BYTES,
    nowMs: Long = System.currentTimeMillis(),
) {
    if (!dir.isDirectory) return
    val files = dir.listFiles().orEmpty()
    files.filter { it.isFile && it.name.endsWith(".tmp") && nowMs - it.lastModified() > STALE_TEMP_FILE_AGE_MS }
        .forEach { it.delete() }

    val cached = files.filter { it.isFile && !it.name.endsWith(".tmp") }
        .sortedBy { it.lastModified() }
        .toMutableList()
    var total = cached.sumOf { it.length() }
    for (file in cached) {
        if (total <= maxTotalBytes) break
        if (keepFile != null && file.absolutePath == keepFile.absolutePath) continue
        val length = file.length()
        if (file.delete()) {
            total -= length
        }
    }
}

private fun extractLocalVideoPreview(file: File): VideoPreviewEntry {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val (w, h) = if (rotation % 180 != 0) rawH to rawW else rawW to rawH
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            ?.equals("yes", ignoreCase = true) == true
        val meta = if (w > 0 && h > 0) LocalVideoMeta(w, h, duration, hasAudio) else null
        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { rawBitmap ->
            scaleDownBitmap(rawBitmap, MAX_THUMBNAIL_DIMENSION_PX)
        }
        VideoPreviewEntry(meta = meta, thumbnail = frame?.asImageBitmap())
    } catch (_: Throwable) {
        VideoPreviewEntry(meta = null, thumbnail = null)
    } finally {
        runCatching { retriever.release() }
    }
}

private fun scaleDownBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
    val maxSide = maxOf(bitmap.width, bitmap.height)
    if (maxSide <= maxDimension || maxSide <= 0) return bitmap
    val ratio = maxDimension.toFloat() / maxSide.toFloat()
    val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
    val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true).also { scaled ->
        if (scaled !== bitmap) bitmap.recycle()
    }
}

private fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

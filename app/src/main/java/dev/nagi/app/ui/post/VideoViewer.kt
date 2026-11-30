package dev.nagi.app.ui.post

import android.content.ContentValues
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.nagi.app.ui.components.CapsuleButton
import dev.nagi.app.ui.components.CapsuleStyle
import dev.nagi.app.ui.components.ChromeIconButton
import dev.nagi.app.ui.components.NagiIconAction
import dev.nagi.app.ui.components.NagiIcons
import dev.nagi.app.ui.theme.NagiThemeTokens
import dev.nagi.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private class VideoPlayerHolder {
    val player: MediaPlayer = MediaPlayer()
    private var surface: Surface? = null
    @Volatile
    var released: Boolean = false
        private set
    @Volatile
    var prepared: Boolean = false

    fun attachSurface(surfaceTexture: SurfaceTexture) {
        if (released) return
        detachSurface()
        val created = Surface(surfaceTexture)
        surface = created
        runCatching { player.setSurface(created) }
    }

    fun detachSurface() {
        if (!released) {
            runCatching { player.setSurface(null) }
        }
        surface?.release()
        surface = null
    }

    fun release() {
        if (released) return
        released = true
        prepared = false
        detachSurface()
        runCatching { player.reset() }
        runCatching { player.release() }
    }
}

private suspend fun saveVideoToGallery(
    context: Context,
    file: File,
    mimeType: String,
    extension: String,
): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "nagi_${System.currentTimeMillis()}.$extension")
        put(MediaStore.Video.Media.MIME_TYPE, mimeType)
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Nagi")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
    try {
        val out = resolver.openOutputStream(uri) ?: run {
            resolver.delete(uri, null, null)
            return@withContext false
        }
        out.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } catch (_: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        false
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun VideoViewer(
    url: String,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val colors = NagiThemeTokens.colors
    val typography = NagiThemeTokens.typography

    var attempt by remember(url) { mutableIntStateOf(0) }
    var localFile by remember(url) { mutableStateOf<File?>(null) }
    var resolvedUrl by remember(url) { mutableStateOf(url) }
    var errorMessage by remember(url) { mutableStateOf<String?>(null) }
    var downloadedBytes by remember(url) { mutableLongStateOf(0L) }
    var totalBytes by remember(url) { mutableStateOf<Long?>(null) }

    var videoWidth by remember(url) { mutableIntStateOf(0) }
    var videoHeight by remember(url) { mutableIntStateOf(0) }
    var durationMs by remember(url) { mutableLongStateOf(0L) }
    var positionMs by remember(url) { mutableLongStateOf(0L) }
    var scrubbingPositionMs by remember(url) { mutableStateOf<Long?>(null) }
    var seekHoldUntilMs by remember(url) { mutableLongStateOf(0L) }
    var hasAudio by remember(url) { mutableStateOf(false) }
    var muted by remember(url) { mutableStateOf(isGifMp4Url(url)) }
    var isPrepared by remember(url) { mutableStateOf(false) }
    var isPlaying by remember(url) { mutableStateOf(false) }
    var busyAction by remember { mutableStateOf(false) }
    val progressFlow = remember(url, attempt) { MutableStateFlow(0L to null as Long?) }

    val (mimeType, extension) = remember(resolvedUrl) { videoFormatForUrl(resolvedUrl) }
    val saveDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(mimeType),
    ) { targetUri ->
        val source = localFile ?: return@rememberLauncherForActivityResult
        if (targetUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(targetUri)?.use { output ->
                        source.inputStream().use { input -> input.copyTo(output) }
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "视频已保存" else "保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(progressFlow) {
        progressFlow.collect { (bytes, total) ->
            downloadedBytes = bytes
            totalBytes = total
        }
    }

    LaunchedEffect(url, attempt) {
        localFile = null
        errorMessage = null
        downloadedBytes = 0L
        totalBytes = null
        isPrepared = false
        isPlaying = false
        positionMs = 0L
        when (
            val result = VideoCache.getOrFetch(
                context = context,
                url = url,
                onProgress = { bytes, total ->
                    progressFlow.value = bytes to total
                },
            )
        ) {
            is VideoCacheResult.Ready -> {
                resolvedUrl = result.resolvedUrl
                val preview = VideoCache.readMetaAndThumbnail(url, result.file)
                preview.meta?.let { meta ->
                    if (meta.width > 0 && meta.height > 0) {
                        videoWidth = meta.width
                        videoHeight = meta.height
                    }
                    if (meta.durationMs > 0L) durationMs = meta.durationMs
                    hasAudio = meta.hasAudio
                }
                localFile = result.file
            }
            is VideoCacheResult.Failed -> {
                errorMessage = result.reason
            }
        }
    }

    val activeFile = localFile
    val holder = remember(activeFile, attempt) {
        if (activeFile != null) VideoPlayerHolder() else null
    }

    DisposableEffect(holder, activeFile) {
        if (holder != null && activeFile != null) {
            runCatching {
                holder.player.setDataSource(activeFile.absolutePath)
                holder.player.isLooping = true
                holder.player.setOnVideoSizeChangedListener { _, w, h ->
                    if (w > 0 && h > 0) {
                        videoWidth = w
                        videoHeight = h
                    }
                }
                holder.player.setOnPreparedListener { mp ->
                    if (holder.released) return@setOnPreparedListener
                    holder.prepared = true
                    isPrepared = true
                    val d = mp.duration.toLong()
                    if (d > 0L) durationMs = d
                    if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                        videoWidth = mp.videoWidth
                        videoHeight = mp.videoHeight
                    }
                    if (!hasAudio) {
                        val audioTrackFound = runCatching {
                            mp.trackInfo.any { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO }
                        }.getOrDefault(false)
                        if (audioTrackFound) hasAudio = true
                    }
                    val vol = if (muted) 0f else 1f
                    runCatching { mp.setVolume(vol, vol) }
                    runCatching {
                        mp.start()
                        isPlaying = true
                    }.onFailure {
                        isPlaying = false
                    }
                }
                holder.player.setOnErrorListener { _, _, _ ->
                    isPrepared = false
                    isPlaying = false
                    errorMessage = "系统播放器无法解码该视频"
                    true
                }
                holder.player.prepareAsync()
            }.onFailure {
                errorMessage = "无法初始化视频播放器"
            }
        }
        onDispose {
            holder?.release()
        }
    }

    LaunchedEffect(holder, muted, isPrepared) {
        if (holder != null && isPrepared && !holder.released) {
            val vol = if (muted) 0f else 1f
            runCatching { holder.player.setVolume(vol, vol) }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, holder) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && holder != null && holder.prepared && !holder.released) {
                runCatching {
                    if (holder.player.isPlaying) {
                        holder.player.pause()
                    }
                }
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latestScrubbing by rememberUpdatedState(scrubbingPositionMs)
    val latestSeekHoldUntil by rememberUpdatedState(seekHoldUntilMs)
    LaunchedEffect(holder, isPrepared, isPlaying) {
        while (holder != null && isPrepared && isPlaying && !holder.released) {
            if (latestScrubbing == null && SystemClock.elapsedRealtime() >= latestSeekHoldUntil) {
                val pos = runCatching { holder.player.currentPosition.toLong() }.getOrDefault(positionMs)
                positionMs = pos.coerceAtLeast(0L)
            }
            delay(100L)
        }
    }

    fun togglePlayPause() {
        if (holder == null || !isPrepared || holder.released) return
        runCatching {
            if (isPlaying) {
                holder.player.pause()
                isPlaying = false
            } else {
                holder.player.start()
                isPlaying = true
            }
        }
    }

    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !colors.isDark
                    isAppearanceLightNavigationBars = !colors.isDark
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeFile != null && errorMessage == null) {
                        CapsuleButton(
                            text = "保存",
                            icon = NagiIcons.Download,
                            enabled = !busyAction,
                            onClick = {
                                if (busyAction) return@CapsuleButton
                                busyAction = true
                                scope.launch {
                                    try {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                            val saved = saveVideoToGallery(context, activeFile, mimeType, extension)
                                            Toast.makeText(
                                                context,
                                                if (saved) "已保存到相册" else "保存失败",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            saveDocumentLauncher.launch("nagi_${System.currentTimeMillis()}.$extension")
                                        }
                                    } finally {
                                        busyAction = false
                                    }
                                }
                            },
                            style = CapsuleStyle.Neutral,
                        )
                        CapsuleButton(
                            text = "分享",
                            icon = NagiIcons.Share,
                            enabled = !busyAction,
                            onClick = {
                                if (busyAction) return@CapsuleButton
                                busyAction = true
                                scope.launch {
                                    try {
                                        val shareUri = prepareShareImageUri(
                                            context = context,
                                            fileName = "nagi_${resolvedUrl.hashCode().toUInt()}.$extension",
                                        ) { dest ->
                                            activeFile.copyTo(dest, overwrite = true)
                                        }
                                        launchShareImageIntent(context, shareUri, mimeType, "分享视频")
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "分享失败", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        busyAction = false
                                    }
                                }
                            },
                            style = CapsuleStyle.Neutral,
                        )
                    }
                    if (errorMessage == null) {
                        CapsuleButton(
                            text = "外部打开",
                            icon = NagiIcons.Globe,
                            onClick = { uriHandler.openUri(resolvedUrl) },
                            style = CapsuleStyle.Neutral,
                        )
                    }
                }
                ChromeIconButton(
                    icon = NagiIcons.Close,
                    description = "关闭",
                    onClick = close,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
                    .testTag("video-viewport"),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    errorMessage != null -> Column(
                        modifier = Modifier.padding(horizontal = Space.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "视频加载失败",
                            style = typography.body,
                            color = colors.textPrimary,
                        )
                        val detail = errorMessage?.takeIf { it.isNotBlank() && it != "视频加载失败" }
                        if (detail != null) {
                            Text(
                                text = detail,
                                style = typography.metadata,
                                color = colors.textSecondary,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CapsuleButton(
                                text = "重试",
                                onClick = { attempt++ },
                                icon = NagiIcons.Refresh,
                                style = CapsuleStyle.Neutral,
                            )
                            CapsuleButton(
                                text = "外部打开",
                                onClick = { uriHandler.openUri(resolvedUrl) },
                                icon = NagiIcons.Globe,
                                style = CapsuleStyle.SelectedGold,
                            )
                        }
                    }

                    activeFile == null || holder == null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val progress = totalBytes?.takeIf { it > 0L }?.let { total ->
                            (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        }
                        if (progress != null) {
                            CircularProgressIndicator(
                                progress = { progress },
                                color = colors.goldAccent,
                                strokeWidth = 2.5.dp,
                            )
                        } else {
                            CircularProgressIndicator(
                                color = colors.goldAccent,
                                strokeWidth = 2.5.dp,
                            )
                        }
                        val label = if (progress != null) {
                            "正在加载视频 ${(progress * 100).toInt()}%"
                        } else {
                            "正在加载视频…"
                        }
                        Text(
                            text = label,
                            style = typography.metadata,
                            color = colors.textSecondary,
                        )
                    }

                    else -> BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = Space.md, vertical = Space.xs),
                        contentAlignment = Alignment.Center,
                    ) {
                        val ratio = if (videoWidth > 0 && videoHeight > 0) {
                            videoWidth.toFloat() / videoHeight.toFloat()
                        } else {
                            16f / 9f
                        }
                        val boxWidth = maxWidth
                        val boxHeight = maxHeight
                        val fittedWidth: androidx.compose.ui.unit.Dp
                        val fittedHeight: androidx.compose.ui.unit.Dp
                        if (boxWidth / boxHeight > ratio) {
                            fittedHeight = boxHeight
                            fittedWidth = boxHeight * ratio
                        } else {
                            fittedWidth = boxWidth
                            fittedHeight = boxWidth / ratio
                        }
                        val tapInteraction = remember { MutableInteractionSource() }
                        val currentDisplayPos = (scrubbingPositionMs ?: positionMs).coerceAtLeast(0L)
                        Box(
                            modifier = Modifier
                                .width(fittedWidth)
                                .height(fittedHeight)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .semantics {
                                    contentDescription = if (isPlaying) "视频播放中，点击暂停" else "视频已暂停，点击播放"
                                    stateDescription = "${formatVideoDuration(currentDisplayPos)} / ${formatVideoDuration(durationMs)}"
                                }
                                .clickable(
                                    enabled = isPrepared,
                                    role = Role.Button,
                                    interactionSource = tapInteraction,
                                    indication = null,
                                    onClickLabel = if (isPlaying) "暂停视频" else "播放视频",
                                    onClick = ::togglePlayPause,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    TextureView(ctx).apply {
                                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                            override fun onSurfaceTextureAvailable(
                                                surface: SurfaceTexture,
                                                width: Int,
                                                height: Int,
                                            ) {
                                                holder.attachSurface(surface)
                                            }

                                            override fun onSurfaceTextureSizeChanged(
                                                surface: SurfaceTexture,
                                                width: Int,
                                                height: Int,
                                            ) = Unit

                                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                                holder.detachSurface()
                                                return true
                                            }

                                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (isPrepared && !isPlaying) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.56f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = NagiIcons.Play,
                                        contentDescription = null,
                                        modifier = Modifier.size(26.dp),
                                        tint = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (activeFile != null && errorMessage == null) {
                val effectiveDuration = durationMs.coerceAtLeast(1L)
                val displayPosition = (scrubbingPositionMs ?: positionMs).coerceIn(0L, effectiveDuration)
                val sliderFraction = if (durationMs > 0L) {
                    (displayPosition.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    shape = RoundedCornerShape(20.dp),
                    color = colors.insetContainer,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.xs, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        NagiIconAction(
                            icon = if (isPlaying) NagiIcons.Pause else NagiIcons.Play,
                            description = if (isPlaying) "暂停" else "播放",
                            enabled = isPrepared,
                            onClick = ::togglePlayPause,
                            tint = colors.textPrimary,
                        )
                        Text(
                            text = formatVideoDuration(displayPosition),
                            style = typography.metadata.copy(fontFeatureSettings = "tnum"),
                            color = colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Slider(
                            value = sliderFraction,
                            onValueChange = { fraction ->
                                if (durationMs > 0L) {
                                    scrubbingPositionMs = (fraction * effectiveDuration).toLong()
                                }
                            },
                            onValueChangeFinished = {
                                val target = scrubbingPositionMs
                                scrubbingPositionMs = null
                                if (target != null && holder != null && isPrepared && !holder.released) {
                                    seekHoldUntilMs = SystemClock.elapsedRealtime() + 350L
                                    runCatching {
                                        holder.player.seekTo(target.toInt())
                                        positionMs = target
                                    }
                                }
                            },
                            enabled = isPrepared && durationMs > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = "播放进度" },
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(colors.goldAccent),
                                )
                            },
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier = Modifier.height(4.dp),
                                    colors = SliderDefaults.colors(
                                        activeTrackColor = colors.goldAccent,
                                        inactiveTrackColor = colors.cardBorder,
                                    ),
                                    thumbTrackGapSize = 0.dp,
                                    drawStopIndicator = null,
                                )
                            },
                        )
                        Text(
                            text = formatVideoDuration(durationMs),
                            style = typography.metadata.copy(fontFeatureSettings = "tnum"),
                            color = colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (hasAudio) {
                            NagiIconAction(
                                icon = if (muted) NagiIcons.VolumeOff else NagiIcons.VolumeOn,
                                description = if (muted) "取消静音" else "静音",
                                enabled = isPrepared,
                                onClick = { muted = !muted },
                                tint = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

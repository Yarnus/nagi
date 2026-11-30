package dev.nagi.app.ui.post

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.nagi.app.data.ReadingPreferences
import dev.nagi.app.ui.components.CapsuleButton
import dev.nagi.app.ui.components.CapsuleStyle
import dev.nagi.app.ui.components.FlatCard
import dev.nagi.app.ui.components.NagiIcons
import dev.nagi.app.ui.components.TrackSlotImageReadiness
import dev.nagi.app.ui.components.formatAuthorDisplayName
import dev.nagi.app.ui.theme.NagiThemeTokens
import dev.nagi.app.ui.theme.Space
import dev.nagi.sdk.ContentAlignment
import dev.nagi.sdk.ContentBlock
import dev.nagi.sdk.MediaKind
import kotlin.math.roundToInt

private val MaxInlineImageHeight = 460.dp
private val InlineImagePlaceholderHeight = 140.dp
private val InlineImageFailedHeight = 120.dp
private val ShareCardStaticMediaShape = RoundedCornerShape(8.dp)
private val ShareCardStaticCollapseShape = RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp)
private val inlineImageIntrinsicSizes = android.util.LruCache<String, Size>(128)

internal val LocalAllowHardwareImages = staticCompositionLocalOf { true }
internal val LocalShareCardMode = staticCompositionLocalOf { false }
internal val LocalOpenVideo = staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
internal fun rememberPostImageModel(url: String, retryKey: Int = 0): Any {
    val allowHardware = LocalAllowHardwareImages.current
    if (allowHardware && retryKey == 0) return url
    val context = LocalContext.current
    return remember(context, url, allowHardware, retryKey) {
        ImageRequest.Builder(context)
            .data(url)
            .apply {
                if (!allowHardware) allowHardware(false)
                if (retryKey > 0) setParameter("retry", retryKey)
            }
            .build()
    }
}

@Composable
fun ContentBlocks(
    blocks: List<ContentBlock>,
    preferences: ReadingPreferences,
    onImage: (String) -> Unit,
) = ContentBlocks(blocks = blocks, preferences = preferences, onImage = onImage, onVideo = null)

@Composable
fun ContentBlocks(
    blocks: List<ContentBlock>,
    preferences: ReadingPreferences,
    onImage: (String) -> Unit,
    onVideo: ((String) -> Unit)?,
) {
    val inheritedOpenVideo = LocalOpenVideo.current
    val resolvedOpenVideo = onVideo ?: inheritedOpenVideo
    if (resolvedOpenVideo != null) {
        CompositionLocalProvider(LocalOpenVideo provides resolvedOpenVideo) {
            RenderContentBlocks(blocks, preferences, onImage)
        }
    } else {
        var localVideoUrl by rememberSaveable { mutableStateOf<String?>(null) }
        CompositionLocalProvider(LocalOpenVideo provides { localVideoUrl = it }) {
            RenderContentBlocks(blocks, preferences, onImage)
        }
        localVideoUrl?.let { videoUrl ->
            VideoViewer(url = videoUrl, close = { localVideoUrl = null })
        }
    }
}

internal fun collectContentImages(blocks: List<ContentBlock>): List<String> {
    val result = LinkedHashSet<String>()
    fun walk(items: List<ContentBlock>) {
        items.forEach { block ->
            when (block) {
                is ContentBlock.Image -> result.add(block.url)
                is ContentBlock.Heading -> walk(block.children)
                is ContentBlock.Divider -> walk(block.children)
                is ContentBlock.Aligned -> walk(block.children)
                is ContentBlock.Styled -> walk(block.children)
                is ContentBlock.ListBlock -> block.items.forEach(::walk)
                is ContentBlock.Table -> block.rows.forEach { row -> row.forEach { walk(it.content) } }
                is ContentBlock.Collapse -> walk(block.children)
                is ContentBlock.Quote,
                is ContentBlock.Text,
                is ContentBlock.Code,
                is ContentBlock.Media,
                is ContentBlock.Dice,
                -> Unit
            }
        }
    }
    walk(blocks)
    return result.toList()
}

internal fun collectVisibleCardMediaUrls(blocks: List<ContentBlock>): List<String> {
    val result = LinkedHashSet<String>()
    fun walk(items: List<ContentBlock>) {
        items.forEach { block ->
            when (block) {
                is ContentBlock.Text -> block.smiles.forEach { result.add(it.smile.url) }
                is ContentBlock.Image -> result.add(block.url)
                is ContentBlock.Heading -> walk(block.children)
                is ContentBlock.Divider -> walk(block.children)
                is ContentBlock.Aligned -> walk(block.children)
                is ContentBlock.Styled -> walk(block.children)
                is ContentBlock.ListBlock -> block.items.forEach(::walk)
                is ContentBlock.Table -> block.rows.forEach { row -> row.forEach { walk(it.content) } }
                // Collapse blocks render closed on share cards, and Quote blocks render text-only summaries.
                is ContentBlock.Collapse,
                is ContentBlock.Quote,
                is ContentBlock.Code,
                is ContentBlock.Media,
                is ContentBlock.Dice,
                -> Unit
            }
        }
    }
    walk(blocks)
    return result.toList()
}

internal fun resolveContentImageClick(
    blocks: List<ContentBlock>,
    clickedUrl: String,
): Pair<List<String>, Int> {
    val postImages = collectContentImages(blocks)
    val matched = postImages.indexOf(clickedUrl)
    return if (matched >= 0) postImages to matched else listOf(clickedUrl) to 0
}

internal fun hasCopyablePlainText(blocks: List<ContentBlock>): Boolean = blocks.any { block ->
    when (block) {
        is ContentBlock.Text -> block.value.isNotBlank()
        is ContentBlock.Heading -> hasCopyablePlainText(block.children)
        is ContentBlock.Divider -> true
        is ContentBlock.Aligned -> hasCopyablePlainText(block.children)
        is ContentBlock.Styled -> hasCopyablePlainText(block.children)
        is ContentBlock.ListBlock -> block.items.any(::hasCopyablePlainText)
        is ContentBlock.Code -> block.value.isNotBlank()
        is ContentBlock.Quote -> hasCopyablePlainText(block.children)
        is ContentBlock.Table -> block.rows.any { row -> row.size > 1 || row.any { hasCopyablePlainText(it.content) } }
        is ContentBlock.Media -> block.url.isNotBlank()
        is ContentBlock.Collapse,
        is ContentBlock.Image,
        is ContentBlock.Dice,
        -> true
    }
}

internal fun contentPlainText(blocks: List<ContentBlock>): String {
    fun render(items: List<ContentBlock>): String = items.mapNotNull { block ->
        when (block) {
            is ContentBlock.Text -> block.value.takeIf { it.isNotEmpty() }
            is ContentBlock.Heading -> render(block.children).takeIf { it.isNotBlank() }
            is ContentBlock.Divider -> {
                val title = render(block.children)
                if (title.isBlank()) "------" else "=== $title ==="
            }
            is ContentBlock.Aligned -> render(block.children).takeIf { it.isNotBlank() }
            is ContentBlock.Styled -> render(block.children).takeIf { it.isNotBlank() }
            is ContentBlock.ListBlock -> block.items.mapIndexedNotNull { index, item ->
                render(item).takeIf { it.isNotBlank() }?.let { body ->
                    if (block.ordered) "${index + 1}. $body" else "• $body"
                }
            }.joinToString("\n").takeIf { it.isNotBlank() }
            is ContentBlock.Code -> block.value.takeIf { it.isNotBlank() }
            is ContentBlock.Quote -> {
                val body = render(block.children)
                val header = block.author?.let { "引用 ${formatAuthorDisplayName(it)}：" } ?: "引用："
                if (body.isBlank()) null else "$header\n$body"
            }
            is ContentBlock.Table -> block.rows.joinToString("\n") { row ->
                row.joinToString(" | ") { cell -> render(cell.content).replace('\n', ' ') }
            }.takeIf { it.isNotBlank() }
            is ContentBlock.Collapse -> {
                val body = render(block.children)
                if (body.isBlank()) "[${block.title}]" else "[${block.title}]\n$body"
            }
            is ContentBlock.Image -> "[图片] ${block.url}"
            is ContentBlock.Media -> block.url
            is ContentBlock.Dice -> if (block.total == null) "[骰子 ${block.expression}]" else "[骰子 ${block.expression} = ${block.total}]"
        }
    }.joinToString("\n").trim()
    return render(blocks)
}

@Composable
private fun RenderContentBlocks(
    blocks: List<ContentBlock>,
    preferences: ReadingPreferences,
    onImage: (String) -> Unit,
    textAlign: TextAlign = TextAlign.Start,
    isHeading: Boolean = false,
) {
    val colors = NagiThemeTokens.colors
    val typography = NagiThemeTokens.typography
    val blockShape = RoundedCornerShape(12.dp)
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = when (textAlign) {
            TextAlign.Center -> Alignment.CenterHorizontally
            TextAlign.End -> Alignment.End
            else -> Alignment.Start
        },
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        blocks.forEach { block ->
            when (block) {
                is ContentBlock.Text -> PostParagraph(block, preferences, textAlign, isHeading)

                is ContentBlock.Heading -> Column(Modifier.fillMaxWidth().semantics { heading() }) {
                    RenderContentBlocks(block.children, preferences, onImage, textAlign, isHeading = true)
                    HorizontalDivider(Modifier.padding(top = Space.xs), color = colors.cardBorder)
                }

                is ContentBlock.Divider -> Column(Modifier.fillMaxWidth()) {
                    RenderContentBlocks(block.children, preferences, onImage, textAlign, isHeading = true)
                    HorizontalDivider(Modifier.padding(top = Space.xs), color = colors.cardBorder)
                }

                is ContentBlock.Aligned -> RenderContentBlocks(block.children, preferences, onImage,
                    when (block.alignment) {
                        ContentAlignment.START -> TextAlign.Start
                        ContentAlignment.CENTER -> TextAlign.Center
                        ContentAlignment.END -> TextAlign.End
                    }, isHeading)

                is ContentBlock.Styled -> {
                    val currentStyle = LocalPostStyleOverride.current
                    val authorBg = block.style.background?.let(::Color)
                    val nextBg = authorBg ?: currentStyle.background
                    val effectiveBg = nextBg ?: colors.cardSurface
                    val nextTextColor = resolveStyledTextColor(
                        authorTextColor = block.style.textColor,
                        authorBackground = nextBg,
                        effectiveBackground = effectiveBg,
                        inheritedTextColor = currentStyle.textColor,
                        defaultTextColor = colors.textPrimary,
                    )
                    val nextScale = (currentStyle.fontScale * (block.style.fontScale ?: 1f)).coerceIn(0.5f, 2.5f)
                    val nextAlign = when (block.style.alignment) {
                        ContentAlignment.START -> TextAlign.Start
                        ContentAlignment.CENTER -> TextAlign.Center
                        ContentAlignment.END -> TextAlign.End
                        null -> textAlign
                    }
                    CompositionLocalProvider(
                        LocalPostStyleOverride provides PostStyleOverride(
                            background = nextBg,
                            textColor = nextTextColor,
                            fontScale = nextScale,
                        ),
                    ) {
                        if (authorBg != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(authorBg)
                                    .padding(Space.sm),
                            ) {
                                RenderContentBlocks(block.children, preferences, onImage, nextAlign, isHeading)
                            }
                        } else {
                            RenderContentBlocks(block.children, preferences, onImage, nextAlign, isHeading)
                        }
                    }
                }

                is ContentBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    val styleOverride = LocalPostStyleOverride.current
                    block.items.forEachIndexed { index, item ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                text = if (block.ordered) "${index + 1}. " else "• ",
                                color = styleOverride.textColor ?: colors.textPrimary,
                                style = typography.postBody.copy(
                                    fontSize = (preferences.fontSize * styleOverride.fontScale).sp,
                                    lineHeight = (preferences.effectiveLineHeight * styleOverride.fontScale).sp,
                                ),
                            )
                            Box(Modifier.weight(1f)) {
                                RenderContentBlocks(item, preferences, onImage, textAlign, isHeading)
                            }
                        }
                    }
                }

                is ContentBlock.Media -> {
                    val fileName = block.url.substringBefore('?').substringAfterLast('/').ifBlank { block.url }
                    if (LocalShareCardMode.current) {
                        val kindLabel = when (block.kind) {
                            MediaKind.AUDIO -> "音频"
                            MediaKind.VIDEO -> "视频"
                            MediaKind.ATTACHMENT -> "附件"
                        }
                        Row(
                            modifier = Modifier
                                .clip(ShareCardStaticMediaShape)
                                .background(colors.insetContainer)
                                .border(0.5.dp, colors.cardBorder, ShareCardStaticMediaShape)
                                .padding(horizontal = Space.sm, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = NagiIcons.Link,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = colors.textSecondary,
                            )
                            Text(
                                text = "$kindLabel · $fileName",
                                style = typography.metadata,
                                color = colors.textSecondary,
                            )
                        }
                    } else if (block.kind == MediaKind.VIDEO && isInAppPlayableVideoUrl(block.url)) {
                        val openVideo = LocalOpenVideo.current
                        PostVideoBlock(
                            url = block.url,
                            fileName = fileName,
                            onPlay = { target ->
                                if (openVideo != null) openVideo(target) else uriHandler.openUri(target)
                            },
                        )
                    } else {
                        val label = when (block.kind) {
                            MediaKind.AUDIO -> "打开音频"
                            MediaKind.VIDEO -> "打开视频"
                            MediaKind.ATTACHMENT -> "打开附件"
                        }
                        CapsuleButton(
                            text = "$label：$fileName",
                            onClick = { uriHandler.openUri(block.url) },
                            icon = NagiIcons.Link,
                            style = CapsuleStyle.Neutral,
                        )
                    }
                }

                is ContentBlock.Dice -> {
                    val styleOverride = LocalPostStyleOverride.current
                    Text(
                        text = if (block.total == null) "骰子：${block.expression}（结果不可用）"
                        else "骰子：${block.expression} = ${block.total}" +
                            if (block.rolls.isEmpty()) "" else "（投掷 ${block.rolls.joinToString(" + ")}）",
                        color = styleOverride.textColor ?: colors.textPrimary,
                        style = typography.postBody.copy(
                            fontSize = (preferences.fontSize * styleOverride.fontScale).sp,
                            lineHeight = (preferences.effectiveLineHeight * styleOverride.fontScale).sp,
                        ),
                    )
                }

                is ContentBlock.Image -> PostImageBlock(block.url, onImage)

                is ContentBlock.Code -> FlatCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = blockShape,
                    containerColor = colors.insetContainer,
                    borderColor = colors.cardBorder,
                ) {
                    Text(
                        text = block.value,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(Space.md),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = colors.textPrimary,
                    )
                }

                is ContentBlock.Table -> ContentTable(block, blockShape) { cellContent ->
                    RenderContentBlocks(cellContent, preferences, onImage, textAlign, isHeading)
                }

                is ContentBlock.Quote -> ReplyReferenceCard(block, preferences, onImage)

                is ContentBlock.Collapse -> if (LocalShareCardMode.current) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(ShareCardStaticCollapseShape)
                            .background(colors.insetContainer),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(colors.goldAccent),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = Space.md, vertical = Space.sm),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "折叠内容：${block.title}",
                                style = typography.capsuleLabel,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "完整内容请在原帖展开查看",
                                style = typography.metadata,
                                color = colors.textSecondary,
                            )
                        }
                    }
                } else {
                    var open by rememberSaveable { mutableStateOf(false) }
                    FlatCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = blockShape,
                        containerColor = colors.insetContainer,
                        borderColor = colors.cardBorder,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(role = Role.Button, onClick = { open = !open })
                                    .semantics { stateDescription = if (open) "已展开" else "已折叠" }
                                    .padding(horizontal = Space.md, vertical = Space.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (open) "收起：${block.title}" else "展开：${block.title}",
                                    modifier = Modifier.weight(1f),
                                    style = typography.capsuleLabel,
                                    color = colors.goldText,
                                )
                                Icon(
                                    imageVector = NagiIcons.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .graphicsLayer { rotationZ = if (open) 90f else 0f },
                                    tint = colors.goldText,
                                )
                            }
                            if (open) {
                                HorizontalDivider(thickness = 1.dp, color = colors.cardBorder)
                                Box(Modifier.padding(Space.md)) {
                                    RenderContentBlocks(block.children, preferences, onImage, textAlign, isHeading)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.adaptiveMediaFrame(
    intrinsicSize: Size,
    failed: Boolean,
    maxHeightPx: Int,
    placeholderHeightPx: Int,
    failedHeightPx: Int,
    minHeightPx: Int = 1,
): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val hasIntrinsic = intrinsicSize.isSpecified && intrinsicSize.width > 0f && intrinsicSize.height > 0f
    val desiredHeight = when {
        failed -> failedHeightPx
        hasIntrinsic && width != Constraints.Infinity && width > 0 ->
            (width * (intrinsicSize.height / intrinsicSize.width)).roundToInt()
                .coerceIn(minHeightPx, maxHeightPx.coerceAtLeast(minHeightPx))
        else -> placeholderHeightPx
    }
    val minH = constraints.minHeight
    val maxH = constraints.maxHeight.coerceAtLeast(minH)
    val clamped = desiredHeight.coerceIn(minH, maxH)
    val childConstraints = constraints.copy(
        minWidth = if (width != Constraints.Infinity) width else constraints.minWidth,
        maxWidth = width,
        minHeight = clamped,
        maxHeight = clamped,
    )
    val placeable = measurable.measure(childConstraints)
    layout(placeable.width, placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

@Composable
private fun PostVideoBlock(
    url: String,
    fileName: String,
    onPlay: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = NagiThemeTokens.colors
    val typography = NagiThemeTokens.typography
    val density = LocalDensity.current
    val blockShape = RoundedCornerShape(12.dp)
    var preview by remember(url) { mutableStateOf(VideoCache.peekPreview(url)) }

    LaunchedEffect(url) {
        if (preview != null) return@LaunchedEffect
        val cached = VideoCache.peekCachedFileAsync(context, url)?.first
        val targetFile = cached ?: if (isGifMp4Url(url)) {
            (VideoCache.getOrFetch(context, url, maxBytes = MAX_INLINE_VIDEO_PREVIEW_BYTES) as? VideoCacheResult.Ready)?.file
        } else {
            null
        }
        if (targetFile != null) {
            val loaded = VideoCache.readMetaAndThumbnail(url, targetFile)
            if (loaded.thumbnail != null || loaded.meta != null) {
                preview = loaded
            }
        }
    }

    val thumbnail = preview?.thumbnail
    val meta = preview?.meta
    if (thumbnail != null) {
        val intrinsicSize = remember(meta, thumbnail) {
            if (meta != null && meta.width > 0 && meta.height > 0) {
                Size(meta.width.toFloat(), meta.height.toFloat())
            } else {
                Size(thumbnail.width.toFloat(), thumbnail.height.toFloat())
            }
        }
        val minHeightPx = with(density) { 48.dp.roundToPx() }
        val maxHeightPx = with(density) { MaxInlineImageHeight.roundToPx() }
        val placeholderHeightPx = with(density) { InlineImagePlaceholderHeight.roundToPx() }
        val failedHeightPx = with(density) { InlineImageFailedHeight.roundToPx() }
        val durationText = meta?.durationMs?.takeIf { it > 0L }?.let(::formatVideoDuration)
        val badgeText = if (durationText != null) "MP4 · $durationText" else "MP4"

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .adaptiveMediaFrame(
                    intrinsicSize = intrinsicSize,
                    failed = false,
                    maxHeightPx = maxHeightPx,
                    placeholderHeightPx = placeholderHeightPx,
                    failedHeightPx = failedHeightPx,
                    minHeightPx = minHeightPx,
                )
                .clip(blockShape)
                .background(colors.insetContainer)
                .border(1.dp, colors.cardBorder, blockShape)
                .clickable(role = Role.Button, onClickLabel = "播放视频：$fileName") { onPlay(url) },
        ) {
            Image(
                bitmap = thumbnail,
                contentDescription = "视频缩略图：$fileName，点击播放",
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NagiIcons.Play,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = Color.White,
                )
            }
            Text(
                text = badgeText,
                style = typography.tagBadge.copy(fontFeatureSettings = "tnum"),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(Space.sm)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    } else {
        CapsuleButton(
            text = "播放视频：$fileName",
            onClick = { onPlay(url) },
            icon = NagiIcons.Play,
            style = CapsuleStyle.Neutral,
        )
    }
}

/**
 * Renders an inline post image adapted to the container width while preserving aspect ratio
 * and capping overly tall images at [MaxInlineImageHeight] without cropping horizontal edges.
 */
@Composable
private fun PostImageBlock(
    url: String,
    onImage: (String) -> Unit,
) {
    val colors = NagiThemeTokens.colors
    val typography = NagiThemeTokens.typography
    val density = LocalDensity.current
    val blockShape = RoundedCornerShape(12.dp)
    val candidates = remember(url) { imageFallbackCandidates(url) }
    var candidateIndex by remember(url) { mutableIntStateOf(0) }
    val activeUrl = candidates.getOrElse(candidateIndex) { url }
    var loaded by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    var intrinsicSize by remember(url, activeUrl) {
        mutableStateOf(inlineImageIntrinsicSizes.get(activeUrl) ?: Size.Unspecified)
    }
    var containerWidthPx by remember(url) { mutableIntStateOf(0) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    val trackerToken = remember(url) { Any() }
    TrackSlotImageReadiness(token = trackerToken, settled = loaded || failed)

    val maxHeightPx = with(density) { MaxInlineImageHeight.roundToPx() }
    val placeholderHeightPx = with(density) { InlineImagePlaceholderHeight.roundToPx() }
    val failedHeightPx = with(density) { InlineImageFailedHeight.roundToPx() }
    val hasIntrinsic = intrinsicSize.isSpecified && intrinsicSize.width > 0f && intrinsicSize.height > 0f
    val isTall = loaded && !failed && hasIntrinsic && containerWidthPx > 0 &&
        (containerWidthPx * (intrinsicSize.height / intrinsicSize.width)).roundToInt() > maxHeightPx

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .adaptiveMediaFrame(
                intrinsicSize = intrinsicSize,
                failed = failed,
                maxHeightPx = maxHeightPx,
                placeholderHeightPx = placeholderHeightPx,
                failedHeightPx = failedHeightPx,
            )
            .onSizeChanged { containerWidthPx = it.width }
            .clip(blockShape)
            .background(colors.insetContainer)
            .border(1.dp, colors.cardBorder, blockShape),
    ) {
        if (failed) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClickLabel = "重试加载图片") {
                        candidateIndex = 0
                        failed = false
                        loaded = false
                        intrinsicSize = Size.Unspecified
                        attempt++
                    }
                    .padding(horizontal = Space.md),
                horizontalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = NagiIcons.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = colors.textSecondary,
                )
                Text(
                    text = "图片加载失败，点击重试",
                    style = typography.metadata,
                    color = colors.textSecondary,
                )
            }
        } else {
            val isShareCard = LocalShareCardMode.current
            AsyncImage(
                model = rememberPostImageModel(activeUrl, attempt),
                contentDescription = if (isShareCard) "帖子图片" else "帖子图片，点击查看",
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.TopCenter,
                onSuccess = { state ->
                    loaded = true
                    failed = false
                    val size = state.painter.intrinsicSize
                    intrinsicSize = size
                    if (size.isSpecified && size.width > 0f && size.height > 0f) {
                        inlineImageIntrinsicSizes.put(activeUrl, size)
                    }
                },
                onError = { state ->
                    inlineImageIntrinsicSizes.remove(activeUrl)
                    if (isHttp404Error(state.result.throwable) && candidateIndex + 1 < candidates.size) {
                        candidateIndex++
                    } else {
                        loaded = false
                        failed = true
                        intrinsicSize = Size.Unspecified
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isShareCard) Modifier else Modifier.clickable { onImage(url) }),
            )
            if (isTall) {
                Text(
                    text = "长图",
                    style = typography.tagBadge,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(Space.sm)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

package dev.nagi.app

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.nagi.app.data.ReadingPreferences
import dev.nagi.app.data.VIDEO_CACHE_DIR
import dev.nagi.app.data.calculateAppCacheBytes
import dev.nagi.app.data.clearAppCache
import dev.nagi.app.ui.post.ContentBlocks
import dev.nagi.app.ui.post.LocalShareCardMode
import dev.nagi.app.ui.post.VideoViewer
import dev.nagi.app.ui.post.formatVideoDuration
import dev.nagi.app.ui.post.isGifMp4Url
import dev.nagi.app.ui.post.isInAppPlayableVideoUrl
import dev.nagi.app.ui.post.pruneCacheDir
import dev.nagi.app.ui.post.videoFormatForUrl
import dev.nagi.app.ui.theme.NagiTheme
import dev.nagi.sdk.ContentBlock
import dev.nagi.sdk.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w400dp-h850dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoPlaybackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun detectsPlayableVideoUrlsAndFormats() {
        assertTrue(isInAppPlayableVideoUrl("https://img.nga.cn/attachments/mon_202611/30/7Q55-3zvsZuT6wSgo-6w.gif.mp4"))
        assertTrue(isInAppPlayableVideoUrl("https://example.com/clip.M4V?token=1#t=2"))
        assertTrue(isInAppPlayableVideoUrl("http://example.com/clip.webm"))
        assertFalse(isInAppPlayableVideoUrl("https://www.bilibili.com/video/BV1xx"))
        assertFalse(isInAppPlayableVideoUrl("https://example.com/player.swf"))
        assertFalse(isInAppPlayableVideoUrl("ftp://example.com/clip.mp4"))

        assertTrue(isGifMp4Url("https://img.nga.cn/attachments/mon_202611/30/7Q55-3zvsZuT6wSgo-6w.gif.mp4?t=1"))
        assertFalse(isGifMp4Url("https://img.nga.cn/attachments/mon_202611/30/clip.mp4"))

        assertEquals("video/mp4" to "mp4", videoFormatForUrl("https://example.com/a.mp4?x=1"))
        assertEquals("video/webm" to "webm", videoFormatForUrl("https://example.com/a.webm"))
        assertEquals("video/x-m4v" to "m4v", videoFormatForUrl("https://example.com/a.m4v"))

        assertEquals("0:00", formatVideoDuration(0L))
        assertEquals("0:05", formatVideoDuration(5410L))
        assertEquals("1:05", formatVideoDuration(65000L))
    }

    @Test fun pruneCacheDirEvictsOldestWhileKeepingProtectedFileAndCleaningStaleTmp() {
        val tempRoot = File(RuntimeEnvironment.getApplication().cacheDir, "prune-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val now = 1_000_000L
            val staleTmp = File(tempRoot, "old.tmp").apply {
                writeBytes(ByteArray(128))
                setLastModified(now - 600_000L)
            }
            val freshTmp = File(tempRoot, "active.tmp").apply {
                writeBytes(ByteArray(128))
                setLastModified(now - 10_000L)
            }
            val oldest = File(tempRoot, "oldest.mp4").apply {
                writeBytes(ByteArray(600))
                setLastModified(1000L)
            }
            val middle = File(tempRoot, "middle.mp4").apply {
                writeBytes(ByteArray(600))
                setLastModified(2000L)
            }
            val protectedFile = File(tempRoot, "protected.mp4").apply {
                writeBytes(ByteArray(600))
                setLastModified(500L)
            }

            pruneCacheDir(tempRoot, keepFile = protectedFile, maxTotalBytes = 1200L, nowMs = now)

            assertFalse(staleTmp.exists())
            assertTrue(freshTmp.exists())
            assertFalse(oldest.exists())
            assertTrue(middle.exists())
            assertTrue(protectedFile.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test fun cacheStorageIncludesAndClearsVideoCacheDir() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val videoDir = File(context.cacheDir, VIDEO_CACHE_DIR).apply { mkdirs() }
        val sample = File(videoDir, "sample.mp4").apply { writeBytes(ByteArray(4096)) }

        assertTrue(calculateAppCacheBytes(context) >= 4096L)
        assertEquals(0L, clearAppCache(context))
        assertFalse(sample.exists())
    }

    @Test fun playableMp4InvokesInAppVideoCallbackWhileNonDirectLinkOpensExternally() {
        val openedExternal = mutableListOf<String>()
        val openedInApp = mutableListOf<String>()
        compose.setContent {
            NagiTheme {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { openedExternal += uri }
                }) {
                    Column(Modifier.width(320.dp)) {
                        ContentBlocks(
                            blocks = listOf(
                                ContentBlock.Media("https://img.nga.cn/attachments/sample.mp4", MediaKind.VIDEO),
                                ContentBlock.Media("https://example.com/player.swf", MediaKind.VIDEO),
                            ),
                            preferences = ReadingPreferences(),
                            onImage = {},
                            onVideo = { openedInApp += it },
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("播放视频：sample.mp4").performClick()
        compose.onNodeWithText("打开视频：player.swf").performClick()

        assertEquals(listOf("https://img.nga.cn/attachments/sample.mp4"), openedInApp)
        assertEquals(listOf("https://example.com/player.swf"), openedExternal)
    }

    @Test fun shareCardModeStillRendersStaticVideoTag() {
        compose.setContent {
            NagiTheme("paper") {
                CompositionLocalProvider(LocalShareCardMode provides true) {
                    ContentBlocks(
                        blocks = listOf(ContentBlock.Media("https://img.nga.cn/attachments/clip.mp4", MediaKind.VIDEO)),
                        preferences = ReadingPreferences(theme = "paper"),
                        onImage = {},
                        onVideo = { error("Share card must not trigger playback") },
                    )
                }
            }
        }
        compose.onNodeWithText("视频 · clip.mp4").assertExists()
        compose.onNodeWithText("播放视频：clip.mp4").assertDoesNotExist()
    }

    @Test fun narrowLargeFontVideoButtonRemainsReadable() {
        val opened = mutableListOf<String>()
        val sampleUrl = "https://example.invalid/attachments/sample-video-clip.mp4"
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                NagiTheme("paper") {
                    Column(Modifier.width(280.dp)) {
                        ContentBlocks(
                            blocks = listOf(
                                ContentBlock.Media(sampleUrl, MediaKind.VIDEO),
                            ),
                            preferences = ReadingPreferences(theme = "paper"),
                            onImage = {},
                            onVideo = { opened += it },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("播放视频：sample-video-clip.mp4").assertExists().performClick()
        assertEquals(listOf(sampleUrl), opened)
    }

    @Test fun videoViewerOpensAndClosesCleanlyUnderNarrowLargeFont() {
        var open by mutableStateOf(true)
        val external = mutableListOf<String>()
        val unreachableUrl = "ftp://example.invalid/unreachable.mp4"
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f),
                LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { external += uri }
                },
            ) {
                NagiTheme("dark") {
                    if (open) {
                        VideoViewer(
                            url = unreachableUrl,
                            close = { open = false },
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag("video-viewport").assertExists()
        compose.waitUntil(timeoutMillis = 5_000L) {
            runCatching { compose.onNodeWithText("视频加载失败").assertExists() }.isSuccess
        }
        compose.onNodeWithText("重试").assertExists()
        compose.onNodeWithText("外部打开").assertExists().performClick()
        assertEquals(listOf(unreachableUrl), external)
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.onNodeWithTag("video-viewport").assertDoesNotExist()
    }
}

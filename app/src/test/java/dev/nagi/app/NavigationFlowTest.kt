package dev.nagi.app

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dagger.Module
import dagger.Provides
import dagger.hilt.android.testing.*
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import dev.nagi.app.data.AccountManager
import dev.nagi.app.data.BrowserCookies
import dev.nagi.app.data.LOGIN_URL
import kotlinx.coroutines.runBlocking
import org.junit.Before
import javax.inject.Inject
import dev.nagi.app.data.ReadingDaoProvider
import dev.nagi.app.di.AppModule
import dev.nagi.sdk.MemorySessionStore
import dev.nagi.sdk.NgaClient
import dev.nagi.sdk.SessionStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import javax.inject.Singleton

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [AppModule::class])
object FakeAppModule {
    var clientOverride: NgaClient? = null
    var releaseCheckerOverride: dev.nagi.app.data.ReleaseChecker? = null
    @Provides @Singleton fun sessions(): SessionStore = MemorySessionStore()
    @Provides @Singleton fun browser(): BrowserCookies = FakeBrowserCookies()
    @Provides @Singleton fun client(): NgaClient = clientOverride ?: FakeClient()
    @Provides @Singleton fun daos(): ReadingDaoProvider = FakeDaoProvider()
    @Provides @Singleton fun messageWrites() = dev.nagi.app.data.MessageWriteGuard()
    @Provides @Singleton fun releaseChecker(): dev.nagi.app.data.ReleaseChecker =
        releaseCheckerOverride ?: dev.nagi.app.data.ReleaseChecker { null }
    @Provides @Singleton fun updateCacheStore(): dev.nagi.app.data.UpdateCacheStore =
        dev.nagi.app.data.InMemoryUpdateCacheStore()
    @Provides @Singleton fun releaseUpdates(
        checker: dev.nagi.app.data.ReleaseChecker,
        cacheStore: dev.nagi.app.data.UpdateCacheStore,
    ): dev.nagi.app.data.ReleaseUpdateRepository =
        dev.nagi.app.data.ReleaseUpdateRepository(checker, cacheStore)
}

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var accounts: AccountManager
    @Inject lateinit var cookies: BrowserCookies
    @Inject lateinit var client: NgaClient
    @Before fun inject() { hilt.inject() }

    private fun openAccountItem(label: String) {
        compose.onNodeWithContentDescription("头像菜单").performClick()
        compose.onNodeWithText(label).performClick()
    }

    private fun openRepeatedlyAndReturn(label: String, source: String) {
        val open = compose.onNodeWithText(label).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
        compose.runOnIdle { repeat(2) { open() } }
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText(source).assertIsDisplayed()
        compose.onNodeWithText("Post 0").assertDoesNotExist()
    }

    @Test fun repeatedTopicOpenNeedsOnlyOneBackAndAllowsReopening() {
        compose.onNodeWithText("Forum").performClick()
        openRepeatedlyAndReturn("Title 1", "Title 2")
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Title 2").assertIsDisplayed()
    }

    @Test fun repeatedSearchResultOpenNeedsOnlyOneBack() {
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("query")
        compose.onNodeWithText("所有话题").performClick()
        openRepeatedlyAndReturn("Title 1", "搜索范围：所有版块（切换）")
        compose.onNode(hasSetTextAction()).assertTextEquals("query")
    }

    @Test fun repeatedFavoriteOpenNeedsOnlyOneBack() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithContentDescription("主题操作").performClick()
        compose.onNodeWithText("本地收藏").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("收藏")
        openRepeatedlyAndReturn("Topic", "仅保存在此设备，不同步 NGA")
    }

    @Test fun accountPageBackWorksDuringEnterTransition() {
        compose.onNodeWithContentDescription("头像菜单").performClick()
        compose.onNodeWithText("通知").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("通知").performClick()
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Forum").assertIsDisplayed()
    }

    @Test fun repeatedAccountPageBackCallbacksKeepHome() {
        listOf("短消息", "通知", "短消息", "通知").forEach { label ->
            openAccountItem(label)
            val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            compose.runOnIdle { repeat(3) { back() } }
            compose.waitForIdle()
            compose.onNodeWithText("Forum").assertIsDisplayed()
            compose.onNodeWithContentDescription("头像菜单").assertExists()
        }
    }

    @Test fun homeHasTopActionsWithoutHeaderOrBottomTabs() {
        compose.onNodeWithText("Nagi").assertDoesNotExist()
        compose.onNodeWithText("版块").assertDoesNotExist()
        compose.onNodeWithText("搜索").assertDoesNotExist()
        compose.onNodeWithContentDescription("首页").assertDoesNotExist()
        compose.onNode(androidx.compose.ui.test.hasAnyAncestor(isRoot()) and isSelectable()).assertDoesNotExist()
        compose.onNodeWithContentDescription("筛选版块").assertDoesNotExist()
        compose.onNodeWithContentDescription("刷新").assertDoesNotExist()
        compose.onNodeWithContentDescription("头像菜单")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        listOf("未登录", "登录 NGA", "通知", "短消息", "收藏", "浏览历史", "设置", "关于与反馈")
            .forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("通知").performClick()
        compose.onNodeWithText("请先登录 NGA").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Forum").assertIsDisplayed()
        openAccountItem("设置")
        compose.onNodeWithText("退出当前账号").assertDoesNotExist()
        compose.onNodeWithText("正文字号", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    fun narrowHomeHasIndependentTopAndBottomCapsuleTouchTargets() {
        val avatar = compose.onNodeWithContentDescription("头像菜单")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().boundsInRoot
        val options = compose.onNodeWithContentDescription("版块选项")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().boundsInRoot
        val search = compose.onNodeWithContentDescription("搜索")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Top actions must not overlap", avatar.right <= options.left)
        org.junit.Assert.assertTrue("Search capsule must sit below top bar", search.top > avatar.bottom)
    }

    @Test fun signedInIdentityOpensProfileAndAccountManagementSeparately() {
        compose.runOnIdle {
            runBlocking {
                val attempt = accounts.beginLogin()
                (cookies as FakeBrowserCookies).cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=test-token"
                check(accounts.captureAndSave(attempt, LOGIN_URL))
            }
        }
        compose.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.onAllNodes(hasContentDescription("头像菜单") and SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "User")).fetchSemanticsNodes().isNotEmpty()
        }
        openAccountItem("我的主题")
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("话题").assertIsSelected()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("我的回复")
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("回复").assertIsSelected()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("User")
        compose.onNodeWithText("我的档案").assertIsDisplayed()
        compose.onNodeWithText("UID 77").assertIsDisplayed()
        compose.onNodeWithText("我的主题").performClick()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("话题").assertIsSelected()
        compose.onNodeWithText("此页没有内容").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("我的回复").performClick()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("回复").assertIsSelected()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("管理账号")
        compose.onNodeWithText("账号管理").assertIsDisplayed()
        compose.onNodeWithText("退出当前账号").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("设置")
        compose.onNodeWithText("退出当前账号").assertDoesNotExist()
        compose.onNodeWithText("当前登录 UID：77").assertDoesNotExist()
        compose.onNodeWithText("关于与反馈").performScrollTo().performClick()
        compose.onNodeWithText("前往 GitHub 反馈").assertIsDisplayed()
    }

    @Test fun readerProfileTabsAndPrefilledMessageSurviveNavigation() {
        compose.runOnIdle {
            runBlocking {
                val attempt = accounts.beginLogin()
                (cookies as FakeBrowserCookies).cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=test-token"
                check(accounts.captureAndSave(attempt, LOGIN_URL))
            }
        }
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onAllNodesWithText("Author").onFirst().performClick()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("回复").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("回复").assertIsSelected()
        compose.onNodeWithContentDescription("发送短消息").performScrollTo().performClick()
        compose.onNodeWithText("新建私信").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("User")).assertExists()
        compose.onNodeWithContentDescription("关闭新建私信").performClick()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("短消息").assertDoesNotExist()
        compose.onNodeWithText("回复").assertIsSelected()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("新建私信").assertDoesNotExist()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithText("回复").assertIsSelected()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
    }

    @Test fun directorySearchRestoresQueryAndCancelsWithoutHiddenFiltering() {
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("no match")
        compose.onNodeWithText("所有版块").performClick()
        compose.onNodeWithText("没有匹配的版块").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.onNode(hasSetTextAction()).assertTextContains("no match")
        compose.onNodeWithContentDescription("清空搜索").performClick()
        compose.onNodeWithText("所有话题").assertIsNotEnabled()
        compose.onNodeWithContentDescription("取消搜索").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Forum").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    fun topicHeaderHasIndependentCircularIconActions() {
        compose.onNodeWithText("Forum").performClick()
        val actions = listOf("返回", "搜索当前版面", "发帖").map { label ->
            compose.onNodeWithContentDescription(label).assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        }
        actions.zipWithNext().forEach { (left, right) ->
            org.junit.Assert.assertTrue(left.right <= right.left)
        }
        compose.onNodeWithText("发帖").assertDoesNotExist()
        compose.onNodeWithContentDescription("刷新").assertDoesNotExist()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val image = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(image))
            java.io.File("build/ui-captures/topic-header-320-light.png").apply { parentFile?.mkdirs() }.outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithContentDescription("发帖").performClick()
        compose.onNodeWithText("发布帖子").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭发布帖子").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Forum").assertIsDisplayed()
    }

    @Test fun topicSearchStartsInCurrentForumAndReturnsToList() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithContentDescription("排序方式").performClick()
        compose.onNodeWithText("最近活跃").performClick()
        compose.onNodeWithContentDescription("搜索当前版面").performClick()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithText("搜索范围：Forum（切换）").assertIsDisplayed()
        compose.onNodeWithText("所有版块").assertDoesNotExist()
        compose.onNodeWithText("所有用户").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("query")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.runOnIdle { org.junit.Assert.assertEquals("7" to null, (client as FakeClient).searchScopes.last()) }
        compose.activityRule.scenario.recreate()
        compose.onNode(hasSetTextAction()).assertTextEquals("query")
        compose.onNodeWithText("搜索范围：Forum（切换）").assertIsDisplayed()
        compose.onNodeWithContentDescription("取消搜索").performClick()
        compose.onNodeWithContentDescription("排序方式")
            .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "当前：最近活跃"))
        compose.onNodeWithText("Title 1").assertIsDisplayed()
    }

    @Test fun forumTopicReaderLocalFavoriteAndBack() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("主题操作").performClick()
        compose.onNodeWithText("本地收藏").performClick()
        compose.onNodeWithContentDescription("主题操作").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "已收藏"))
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("收藏")
        compose.onNodeWithText("Topic").assertIsDisplayed()
        compose.onNodeWithText("Topic").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
    }

    @Test fun historyReopensPreviouslyReadTopic() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("浏览历史")
        compose.onNodeWithText("刚刚").assertIsDisplayed()
        compose.onNodeWithText("Topic").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
    }

    @Test fun loginAndLogoutResetReadingScopesAndPreserveGuestFavorites() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithContentDescription("主题操作").performClick()
        compose.onNodeWithText("本地收藏").performClick()
        compose.onNodeWithContentDescription("主题操作").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "已收藏"))
        compose.runOnIdle {
            runBlocking {
                val attempt = accounts.beginLogin()
                (cookies as FakeBrowserCookies).cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=test-token"
                check(accounts.captureAndSave(attempt, LOGIN_URL))
            }
        }
        compose.onNodeWithText("Forum").assertIsDisplayed()
        openAccountItem("收藏")
        compose.onNodeWithText("Topic").assertDoesNotExist()
        openAccountItem("管理账号")
        compose.onNodeWithText("退出当前账号").performClick()
        compose.onNodeWithText("退出当前账号？").assertIsDisplayed()
        compose.onNode(hasText("取消") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("退出当前账号").assertIsDisplayed().performClick()
        compose.onNode(hasText("退出") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Forum").assertIsDisplayed()
        openAccountItem("收藏")
        compose.onNodeWithText("Topic").assertIsDisplayed()
    }
    @Test fun settingsExposePackagedGplLicense() {
        openAccountItem("关于与反馈")
        compose.onNodeWithText("协议适配", substring = true).assertDoesNotExist()
        compose.onNodeWithText("开源许可").performClick()
        compose.onNode(hasText("开源许可") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.runOnIdle {
            val bundledLicense = compose.activity.assets.open("LICENSE").bufferedReader().use { it.readText() }
            org.junit.Assert.assertTrue(bundledLicense.contains("GNU GENERAL PUBLIC LICENSE"))
        }
        compose.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.onAllNodes(hasText("GNU GENERAL PUBLIC LICENSE", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText("关于与反馈").assertIsDisplayed()
    }
    @Test fun globalTopicAndExactUserSearchAreAvailableWithoutChoosingAForum() {
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("query")
        compose.onNodeWithText("所有话题").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithText("搜索范围：所有版块（切换）").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("Test User")
        compose.onNodeWithText("所有用户").performClick()
        compose.onNode(hasText("Test User") and hasClickAction() and !hasSetTextAction()).performClick()
        compose.onNodeWithText("用户详情").assertIsDisplayed()
        compose.onNodeWithContentDescription("发帖：1").assertIsDisplayed()
        compose.onNodeWithContentDescription("发送短消息").assertIsDisplayed()
    }
    @Test fun searchResultsSurviveActivityRecreation() {
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("query")
        compose.onNodeWithText("所有话题").performClick()
        compose.onNodeWithText("搜索范围：所有版块（切换）").performClick()
        compose.onNodeWithText("Forum").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.onNodeWithText("搜索范围：Forum（切换）").assertIsDisplayed()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertTextEquals("query")
        compose.onNodeWithText("搜索范围：Forum（切换）").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1000dp-h600dp")
    fun wideHomeUsesTopActionsWithoutPersistentNavigation() {
        compose.onAllNodes(isSelectable()).assertCountEquals(0)
        compose.onNodeWithText("首页").assertDoesNotExist()
        compose.onNodeWithContentDescription("搜索").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("取消搜索").performClick()
        openAccountItem("收藏")
        compose.onNodeWithText("仅保存在此设备，不同步 NGA").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        openAccountItem("设置")
        compose.onNodeWithText("正文字号", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").assertLeftPositionInRootIsEqualTo(16.dp)
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w610dp-h800dp")
    fun mediumAndCompactWindowsDoNotReintroduceNavigationRail() {
        listOf("w610dp-h800dp", "w1000dp-h600dp", "w400dp-h800dp", "w1000dp-h800dp").forEach { qualifiers ->
            compose.runOnIdle { RuntimeEnvironment.setQualifiers(qualifiers) }
            compose.activityRule.scenario.recreate()
            compose.onNodeWithText("Forum").assertIsDisplayed()
            compose.onAllNodes(isSelectable()).assertCountEquals(0)
            compose.onNodeWithContentDescription("搜索").assertIsDisplayed()
            compose.onNodeWithContentDescription("头像菜单").assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w1000dp-h800dp")
    fun selectedReaderSurvivesExpandedToCompactTransition() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.runOnIdle { RuntimeEnvironment.setQualifiers("w400dp-h800dp") }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
    }

    @Test fun subforumFilterEntryDoesNotExposeFavoriteSwitchesAsFilters() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithContentDescription("子板块筛选").performClick()
        compose.onNodeWithText("子板块筛选").assertIsDisplayed()
        compose.onNodeWithText("当前版块暂无子板块筛选").assertIsDisplayed()
        compose.onNodeWithText("刷新核对").assertIsDisplayed()
        compose.onNodeWithText("同组版块与主题合集").assertDoesNotExist()
    }

    @Test
    fun subforumSheetSwitchesForumInPlaceAndSingleBackReturnsHome() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("更多选项").performClick()
        compose.onNodeWithText("同组版块与主题合集").performClick()
        compose.onNodeWithText("同组版块与主题合集").assertIsDisplayed()
        compose.onNodeWithText("Collection").performClick()
        compose.onNodeWithText("Collection").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Nagi.").assertIsDisplayed()
    }

    @Test
    fun globalTimeFormatterDistinguishesSameDaySameYearAndOtherYear() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val now = java.time.ZonedDateTime.of(2026, 11, 8, 14, 30, 0, 0, zone).toEpochSecond()

        org.junit.Assert.assertEquals("刚刚", dev.nagi.app.ui.topic.formatTime(now - 20, now, zone))
        org.junit.Assert.assertEquals("1 分钟之前", dev.nagi.app.ui.topic.formatTime(now - 60, now, zone))
        org.junit.Assert.assertEquals("15 分钟之前", dev.nagi.app.ui.topic.formatTime(now - 15 * 60, now, zone))
        org.junit.Assert.assertEquals("3 小时之前", dev.nagi.app.ui.topic.formatTime(now - 3 * 3600, now, zone))

        val yesterdaySameYear = java.time.ZonedDateTime.of(2026, 11, 7, 22, 46, 0, 0, zone).toEpochSecond()
        org.junit.Assert.assertEquals("11-07 22:46", dev.nagi.app.ui.topic.formatTime(yesterdaySameYear, now, zone))

        val lastYear = java.time.ZonedDateTime.of(2025, 5, 26, 17, 27, 0, 0, zone).toEpochSecond()
        org.junit.Assert.assertEquals("2025-05-26 17:27", dev.nagi.app.ui.topic.formatTime(lastYear, now, zone))

        org.junit.Assert.assertEquals("10 分钟之前", dev.nagi.app.ui.topic.formatTimeText("2026-11-08 14:20:00", now, zone))
        org.junit.Assert.assertEquals("2025-05-26 17:27", dev.nagi.app.ui.topic.formatTimeText("2025-05-26 17:27", now, zone))
    }

    @Test
    fun readerMenusExposeTopicActionsAndHistoryCanFilterAndClear() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Post 0").assertIsDisplayed()

        compose.onNodeWithContentDescription("主题操作").performClick()
        compose.onNodeWithText("分享主题链接").assertExists()
        compose.onNodeWithText("在浏览器中打开").assertExists()
        compose.onNodeWithText("复制主题链接").performClick()

        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()

        openAccountItem("浏览历史")
        compose.onNodeWithText("Topic").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("不存在")
        compose.onNodeWithText("没有匹配的浏览历史").assertIsDisplayed()
        compose.onNodeWithContentDescription("清除筛选").performClick()
        compose.onNodeWithText("Topic").assertIsDisplayed()
        compose.onNodeWithContentDescription("清空浏览历史").performClick()
        compose.onNodeWithText("清空浏览历史？").assertIsDisplayed()
        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("阅读主题后会在这里留下记录；访客与各账号的历史独立保存").assertIsDisplayed()
    }

    @Test
    fun returningFromBackgroundChecksClipboardAndShowsNonBlockingBanner() {
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(android.content.ClipboardManager::class.java)
        try {
            // Simulate leaving to background, copying a link externally, and returning with focus delayed.
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            clipboard.setPrimaryClip(
                android.content.ClipData.newPlainText("NGA", "https://bbs.nga.cn/read.php?tid=47931570"),
            )
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            compose.runOnUiThread {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(400))
            }
            compose.onNodeWithText("剪贴板链接").assertIsDisplayed()
            compose.onNodeWithText("Topic").assertIsDisplayed()
            compose.onNodeWithText("https://bbs.nga.cn/read.php?tid=47931570").assertIsDisplayed()
            compose.onNodeWithText("忽略").performClick()
            compose.onNodeWithText("剪贴板链接").assertDoesNotExist()
        } finally {
            clipboard.clearPrimaryClip()
        }
    }
}

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w1000dp-h600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TwoPaneReaderFlowTest {
    private val quoteTarget = dev.nagi.sdk.PostReference("2", "201", 1)
    private val base = FakeClient()
    private val fixture = object : NgaClient by base {
        override suspend fun getPosts(topicId: String, page: Int, authorId: String?): dev.nagi.sdk.PostPage {
            return if (topicId == "2") {
                dev.nagi.sdk.PostPage(
                    items = listOf(
                        dev.nagi.sdk.Post(
                            id = "201",
                            floor = 0,
                            author = "TargetAuthor",
                            authorId = "9",
                            avatar = "",
                            date = "2026-01-01",
                            content = listOf(dev.nagi.sdk.ContentBlock.Text("Cross-topic target body")),
                        ),
                    ),
                    title = "Target Topic",
                    authorId = "9",
                    page = page,
                    totalPages = 1,
                    hasMore = false,
                    pageSize = 30,
                    total = 1,
                )
            } else {
                dev.nagi.sdk.PostPage(
                    items = listOf(
                        dev.nagi.sdk.Post(
                            id = "101",
                            floor = 0,
                            author = "Author",
                            authorId = "7",
                            avatar = "",
                            date = "2026-01-01",
                            content = listOf(
                                dev.nagi.sdk.ContentBlock.Quote(
                                    children = listOf(dev.nagi.sdk.ContentBlock.Text("Quoted excerpt")),
                                    author = "TargetAuthor",
                                    reference = quoteTarget,
                                ),
                                dev.nagi.sdk.ContentBlock.Text("Post 0"),
                            ),
                        ),
                    ),
                    title = "Topic",
                    authorId = "7",
                    page = page,
                    totalPages = 1,
                    hasMore = false,
                    pageSize = 30,
                    total = 1,
                )
            }
        }

        override suspend fun getPostPage(reference: dev.nagi.sdk.PostReference): dev.nagi.sdk.PostPage =
            getPosts(reference.topicId, reference.page, null)
    }

    @get:Rule(order = 0) val clientRule = object : org.junit.rules.ExternalResource() {
        override fun before() { FakeAppModule.clientOverride = fixture }
        override fun after() { FakeAppModule.clientOverride = null }
    }
    @get:Rule(order = 1) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun twoPaneReaderSupportsTypographySheetAndInAppCrossTopicQuoteNavigation() {
        compose.onNodeWithText("Forum").performClick()
        compose.onNodeWithText("Title 1").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithText("Post 0").assertIsDisplayed()

        // Right-pane reader menu exposes quick typography sheet
        compose.onNodeWithContentDescription("主题操作").performClick()
        compose.onNodeWithText("阅读排版").assertIsDisplayed().performClick()
        compose.onNodeWithText("正文字号 16 sp · 行高 26 sp").assertExists()
        compose.onNodeWithContentDescription("关闭面板").performClick()

        // Cross-topic quote location navigates in-app and back returns to two-pane list
        compose.onNodeWithText("Quoted excerpt").performClick()
        compose.onNodeWithText("定位到原楼层").performClick()
        compose.onNodeWithText("Cross-topic target body").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("Title 1").assertIsDisplayed()
        compose.onNodeWithText("Post 0").assertIsDisplayed()
    }
}

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationFloorNavigationTest {
    private val base = FakeClient()
    private val fixture = object : NgaClient by base {
        override suspend fun getNotificationFeed(): dev.nagi.sdk.NotificationFeed =
            dev.nagi.sdk.NotificationFeed(
                items = listOf(
                    dev.nagi.sdk.CommunityItem(
                        id = "0:2:67275902:48008446:889404094:1796024565",
                        title = "Reply notification title",
                        summary = "社区通知",
                        actor = "Replier",
                        topicId = "48008446",
                        postId = "889404094",
                        createdAt = 1796024565L,
                        unread = false,
                        unreadKnown = false,
                    ),
                ),
                unreadCount = 0,
            )

        override suspend fun getPosts(topicId: String, page: Int, authorId: String?): dev.nagi.sdk.PostPage {
            val posts = when (page) {
                2 -> (20..24).map { floor ->
                    val pid = if (floor == 23) "889404094" else "900$floor"
                    val body = if (floor == 23) "Target reply floor 23" else "Page 2 floor $floor"
                    dev.nagi.sdk.Post(
                        id = pid,
                        floor = floor,
                        author = "User$floor",
                        authorId = "$floor",
                        avatar = "",
                        date = "2026-11-30",
                        content = listOf(dev.nagi.sdk.ContentBlock.Text(body)),
                    )
                }
                3 -> listOf(
                    dev.nagi.sdk.Post(
                        id = "9040",
                        floor = 40,
                        author = "User40",
                        authorId = "40",
                        avatar = "",
                        date = "2026-11-30",
                        content = listOf(dev.nagi.sdk.ContentBlock.Text("Page 3 floor 40")),
                    ),
                )
                else -> listOf(
                    dev.nagi.sdk.Post(
                        id = "1",
                        floor = 0,
                        author = "Starter",
                        authorId = "7",
                        avatar = "",
                        date = "2026-11-30",
                        content = listOf(dev.nagi.sdk.ContentBlock.Text("Page 1 floor 0")),
                    ),
                )
            }
            return dev.nagi.sdk.PostPage(
                items = posts,
                title = "Target Topic",
                authorId = "7",
                page = page,
                totalPages = 3,
                hasMore = page < 3,
                pageSize = 20,
                total = 53,
            )
        }

        override suspend fun getPostPage(reference: dev.nagi.sdk.PostReference): dev.nagi.sdk.PostPage {
            require(reference.topicId == "48008446" && reference.postId == "889404094")
            return getPosts(reference.topicId, 2, null)
        }
    }

    @get:Rule(order = 0) val clientRule = object : org.junit.rules.ExternalResource() {
        override fun before() { FakeAppModule.clientOverride = fixture }
        override fun after() { FakeAppModule.clientOverride = null }
    }
    @get:Rule(order = 1) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var accounts: AccountManager
    @Inject lateinit var cookies: BrowserCookies

    @Test
    fun clickingNotificationWithPostIdOpensTargetPageAndFloor() {
        hilt.inject()
        compose.runOnIdle {
            runBlocking {
                val attempt = accounts.beginLogin()
                (cookies as FakeBrowserCookies).cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=test-token"
                check(accounts.captureAndSave(attempt, LOGIN_URL))
            }
        }
        compose.waitUntil(5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.onAllNodes(hasContentDescription("头像菜单", substring = true) and SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "User")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithContentDescription("头像菜单", substring = true).performClick()
        compose.onNodeWithText("通知").performClick()
        compose.onNodeWithText("Reply notification title").assertIsDisplayed().performClick()
        compose.onNodeWithText("Target reply floor 23").assertIsDisplayed()
        compose.onNodeWithText("Page 1 floor 0").assertDoesNotExist()
    }
}

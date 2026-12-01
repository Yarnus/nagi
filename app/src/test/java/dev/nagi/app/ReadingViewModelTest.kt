package dev.nagi.app

import androidx.lifecycle.SavedStateHandle
import dev.nagi.app.data.*
import dev.nagi.app.viewmodel.*
import dev.nagi.sdk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private suspend fun readerEnv(
        client: NgaClient = FakeClient(),
        daos: FakeDaoProvider = FakeDaoProvider(),
        sessions: SessionStore = MemorySessionStore(),
        browser: FakeBrowserCookies = FakeBrowserCookies(),
    ): Triple<ReaderViewModel, FakeDaoProvider, AccountManager> {
        val manager = AccountManager(sessions, browser).also { it.initialize() }
        return Triple(ReaderViewModel(client, daos, sessions, manager), daos, manager)
    }

    private suspend fun TopicsViewModel(client: NgaClient, saved: SavedStateHandle): dev.nagi.app.viewmodel.TopicsViewModel {
        val sessions = MemorySessionStore().apply { saveSession(NgaSession("7", "test-token")) }
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        return dev.nagi.app.viewmodel.TopicsViewModel(client, saved, accounts)
    }

    @Test fun queuedSubforumWriteCannotUseSwitchedAccount() = runTest(dispatcher) {
        val sessions = MemorySessionStore().apply { saveSession(NgaSession("7", "test-token")) }
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        var writes = 0
        val client = object : NgaClient by FakeClient() {
            override suspend fun setSubforumVisibility(parentForumId: String, filterId: String, visible: Boolean): WriteResult {
                writes++
                return WriteResult.Confirmed("OK")
            }
        }
        val vm = dev.nagi.app.viewmodel.TopicsViewModel(client, SavedStateHandle(), accounts)
        vm.openForum("-7", null); runCurrent()
        vm.setSubforumVisible(Subforum(Forum("8", "Child", "", ""), "99", 558), false)
        accounts.logout()
        runCurrent()
        assertEquals(0, writes)
        assertNull(vm.filterNotice.value)
    }

    @Test fun subforumWritesRefreshPageOneAndUncertaintyRequiresReadback() = runTest(dispatcher) {
        var writes = 0
        var serverVisible = true
        var outcome: WriteResult = WriteResult.Confirmed("OK")
        val client = object : NgaClient by FakeClient() {
            override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage =
                TopicPage(listOf(Topic("$page", "Title", "Author", "7")), page, 60, page < 2,
                    listOf(Subforum(Forum("8", "Child", "", ""), "99", if (serverVisible) 558 else 41)))
            override suspend fun setSubforumVisibility(parentForumId: String, filterId: String, visible: Boolean): WriteResult {
                writes++
                assertEquals("-7", parentForumId)
                assertEquals("99", filterId)
                if (outcome is WriteResult.Confirmed) serverVisible = visible
                return outcome
            }
        }
        val vm = TopicsViewModel(client, SavedStateHandle())
        vm.openForum("-7", null); runCurrent()
        vm.load(); runCurrent()
        assertEquals(2, vm.state.value.page)
        vm.setSubforumVisible(vm.subforums.value.single(), false); runCurrent()
        assertEquals(1, vm.state.value.page)
        assertFalse(vm.subforums.value.single().selected)
        assertFalse(vm.filterLocked.value)
        outcome = WriteResult.Unconfirmed()
        vm.setSubforumVisible(vm.subforums.value.single(), true); runCurrent()
        assertTrue(vm.filterLocked.value)
        vm.setSubforumVisible(vm.subforums.value.single(), true); runCurrent()
        assertEquals(2, writes)
        vm.load(true); runCurrent()
        assertFalse(vm.filterLocked.value)
        assertFalse(vm.subforums.value.single().selected)
    }

    @Test fun uncertainSubforumWriteStaysLockedAfterForumSwitchAndFailedReadback() = runTest(dispatcher) {
        var failRead = false
        var writes = 0
        val sub = Subforum(Forum("8", "Child", "", ""), "99", 558)
        val client = object : NgaClient by FakeClient() {
            override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage {
                if (failRead && forumId == "-7") throw NgaException.Network()
                return TopicPage(emptyList(), 1, 0, false, listOf(sub))
            }
            override suspend fun setSubforumVisibility(parentForumId: String, filterId: String, visible: Boolean): WriteResult {
                writes++
                return WriteResult.Unconfirmed()
            }
        }
        val vm = TopicsViewModel(client, SavedStateHandle())
        vm.openForum("-7", null); runCurrent()
        vm.setSubforumVisible(sub, false); runCurrent()
        vm.openForum("9", null); runCurrent()
        failRead = true
        vm.openForum("-7", null); runCurrent()
        assertTrue(vm.filterLocked.value)
        vm.setSubforumVisible(sub, false); runCurrent()
        assertEquals(1, writes)
        failRead = false
        vm.load(true); runCurrent()
        assertFalse(vm.filterLocked.value)
    }

    @Test fun acceptedSubforumWriteWithFailedReadbackStaysLockedWithoutReplay() = runTest(dispatcher) {
        var failRead = false
        var writes = 0
        val sub = Subforum(Forum("8", "Child", "", ""), "99", 558)
        val client = object : NgaClient by FakeClient() {
            override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage {
                if (failRead) throw NgaException.Network()
                return TopicPage(emptyList(), 1, 0, false, listOf(sub))
            }
            override suspend fun setSubforumVisibility(parentForumId: String, filterId: String, visible: Boolean): WriteResult {
                writes++
                return WriteResult.Confirmed("OK")
            }
        }
        val vm = TopicsViewModel(client, SavedStateHandle())
        vm.openForum("-7", null); runCurrent()
        failRead = true
        vm.setSubforumVisible(sub, false); runCurrent()
        assertTrue(vm.filterLocked.value)
        assertNotNull(vm.state.value.error)
        assertTrue(vm.filterNotice.value!!.contains("设置已保存"))
        vm.setSubforumVisible(sub, false); runCurrent()
        assertEquals(1, writes)
        failRead = false
        vm.load(true); runCurrent()
        assertFalse(vm.filterLocked.value)
    }

    @Test fun subforumPendingWriteCoalescesAndOldForumResultCannotRefreshNewForum() = runTest(dispatcher) {
        val gate = CompletableDeferred<WriteResult>()
        var writes = 0
        val client = object : NgaClient by FakeClient() {
            override suspend fun setSubforumVisibility(parentForumId: String, filterId: String, visible: Boolean): WriteResult {
                writes++
                return gate.await()
            }
        }
        val vm = TopicsViewModel(client, SavedStateHandle())
        val sub = Subforum(Forum("8", "Child", "", ""), "99", 558)
        vm.openForum("-7", null); runCurrent()
        vm.setSubforumVisible(sub, false)
        vm.setSubforumVisible(sub, false); runCurrent()
        assertEquals(1, writes)
        vm.openForum("9", null); runCurrent()
        gate.complete(WriteResult.Confirmed("OK")); runCurrent()
        assertEquals(0, vm.filterEpoch.value)
        assertNull(vm.filterNotice.value)
    }

    @Test fun historyFailureDoesNotDiscardSuccessfulRead() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        val dao = object : ReadingDao by FakeDao() {
            override suspend fun saveHistory(item: ReadingHistory) { throw java.io.IOException("Storage full") }
        }
        val provider = object : ReadingDaoProvider { override fun forUser(userId: String?) = dao }
        val vm = ReaderViewModel(FakeClient(), provider, sessions, accounts)
        vm.open("1"); runCurrent()
        assertNotNull(vm.state.value.data)
        assertNull(vm.state.value.error)
    }

    @Test fun unknownPaginationDisablesFloorJumpsButAllowsPageNavigation() = runTest(dispatcher) {
        for ((size, pages) in listOf(0 to 4, 30 to 0, 0 to 0)) {
            val delegate = FakeClient()
            val client = object : NgaClient by delegate {
                override suspend fun getPosts(topicId: String, page: Int, authorId: String?): PostPage =
                    delegate.getPosts(topicId, page, authorId).copy(pageSize = size, totalPages = pages)
            }
            val (vm, _, _) = readerEnv(client)
            vm.open("1"); runCurrent()
            vm.jumpToFloor(5); runCurrent()
            assertNull(vm.state.value.targetFloor)
            vm.jumpToFloor(65); runCurrent()
            assertEquals(listOf(1), delegate.postRequests.map { it.first })
            vm.jumpToPage(2); runCurrent()
            assertEquals(2, vm.state.value.data!!.page)
            vm.loadNext(); runCurrent()
            assertEquals(3, vm.state.value.endPage)
        }
    }

    @Test fun sdkFailuresKeepReaderAndTopicPagesRetryable() = runTest(dispatcher) {
        for (error in listOf(NgaException.Network(java.net.SocketTimeoutException()), NgaException.Authentication(),
            NgaException.Restricted(), NgaException.Http(503))) {
            var failure: NgaException? = null
            val delegate = FakeClient()
            val client = object : NgaClient by delegate {
                override suspend fun getPosts(topicId: String, page: Int, authorId: String?): PostPage {
                    failure?.let { throw it }
                    return delegate.getPosts(topicId, page, authorId)
                }
                override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage {
                    failure?.let { throw it }
                    return delegate.getTopics(forumId, page, collectionId, sort)
                }
            }
            val (reader, _, _) = readerEnv(client)
            val topics = TopicsViewModel(client, SavedStateHandle())
            reader.open("1"); topics.openForum("7", null); runCurrent()
            failure = error
            reader.loadNext(); topics.load(); runCurrent()
            assertEquals(10, reader.state.value.items.size)
            assertFalse(reader.state.value.loadingMore)
            assertEquals(userMessage(error), reader.state.value.moreError)
            assertEquals(1, topics.state.value.page)
            assertFalse(topics.state.value.loading)
            assertEquals(userMessage(error), topics.state.value.error)
            failure = null
            reader.retryMore(); topics.load(); runCurrent()
            assertEquals(2, reader.state.value.endPage)
            assertEquals(2, topics.state.value.page)
            assertNull(reader.state.value.moreError)
            assertNull(topics.state.value.error)
        }
    }

    @Test fun onlySuccessfulNetworkReadsPublishFreshRatingBaselines() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        val first = vm.state.value
        assertEquals(1L, first.loadedRevision)
        assertEquals(first.items.map { it.id }, first.loadedPostIds)
        vm.jumpToFloor(first.items[1].floor); runCurrent()
        assertEquals(first.loadedRevision, vm.state.value.loadedRevision)
        client.failPosts = true
        vm.load(); runCurrent()
        assertEquals(first.loadedRevision, vm.state.value.loadedRevision)
        client.failPosts = false
        vm.load(); runCurrent()
        assertEquals(2L, vm.state.value.loadedRevision)
        vm.loadNext(); runCurrent()
        assertEquals(3L, vm.state.value.loadedRevision)
        assertEquals(vm.state.value.more.last().items.map { it.id }, vm.state.value.loadedPostIds)
        assertTrue(first.loadedPostIds.none { it in vm.state.value.loadedPostIds })
        vm.open("2"); runCurrent()
        assertEquals(4L, vm.state.value.loadedRevision)
        vm.open("1"); runCurrent()
        assertEquals(5L, vm.state.value.loadedRevision)
    }

    @Test fun readerRefreshStaysOnCurrentPage() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        vm.load(page = 3); runCurrent()
        vm.load(); runCurrent()
        assertEquals(listOf(1, 3, 3), client.postRequests.map { it.first })
    }
    @Test fun nextPageAppendsWithoutResettingTheListAndStopsAtTheEnd() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        val epoch = vm.state.value.epoch
        vm.loadNext(); vm.loadNext(); runCurrent()
        assertEquals(listOf(1, 2), client.postRequests.map { it.first })
        assertEquals(1..2, vm.state.value.startPage..vm.state.value.endPage)
        assertEquals(20, vm.state.value.items.size)
        assertEquals(epoch, vm.state.value.epoch)
        vm.loadNext(); runCurrent()
        vm.loadNext(); runCurrent()
        assertFalse(vm.state.value.hasMore)
        vm.loadNext(); runCurrent()
        assertEquals(listOf(1, 2, 3, 4), client.postRequests.map { it.first })
    }
    @Test fun failedAppendKeepsPostsAndWaitsForExplicitRetry() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        client.failPosts = true
        vm.loadNext(); runCurrent()
        assertNotNull(vm.state.value.moreError)
        assertNull(vm.state.value.error)
        assertEquals(10, vm.state.value.items.size)
        vm.loadNext(); runCurrent()
        assertEquals(2, client.postRequests.size)
        client.failPosts = false
        vm.retryMore(); runCurrent()
        assertNull(vm.state.value.moreError)
        assertEquals(20, vm.state.value.items.size)
    }
    @Test fun previousPageIsPrependedAndLocatedByPage() = runTest(dispatcher) {
        val (vm, _, _) = readerEnv()
        vm.open("1"); runCurrent()
        vm.load(page = 3); runCurrent()
        assertEquals(1, vm.state.value.headerCount)
        vm.loadPrevious(); runCurrent()
        val state = vm.state.value
        assertEquals(2..3, state.startPage..state.endPage)
        assertEquals(20, state.items.size)
        assertEquals(1, state.headerCount)
        assertEquals(2 to 0, state.locate(1))
        assertEquals(3 to 0, state.locate(11))
        assertEquals(12, state.itemIndex(3, 2))
        assertNull(state.itemIndex(4, 0))
    }
    @Test fun jumpToFloorLoadsTheServerPageAndTargetsTheFloor() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        vm.jumpToFloor(65); runCurrent()
        assertEquals(3, vm.state.value.data!!.page)
        assertEquals(65, vm.state.value.targetFloor)
        vm.jumpToFloor(66); runCurrent()
        assertEquals(listOf(1, 3), client.postRequests.map { it.first })
        assertEquals(66, vm.state.value.targetFloor)
        vm.jumpToFloor(10_000); runCurrent()
        assertEquals(4, vm.state.value.data!!.page)
        vm.jumpToPage(99); runCurrent()
        assertEquals(4, vm.state.value.data!!.page)
    }
    @Test fun jumpToFloorIsIgnoredWhileFilteringByAuthor() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        vm.load(page = 1, authorOnly = true); runCurrent()
        vm.jumpToFloor(65); runCurrent()
        assertEquals(listOf(1, 1), client.postRequests.map { it.first })
    }
    @Test fun savedPositionUsesTheVisiblePageAcrossAppendedPages() = runTest(dispatcher) {
        val (vm, daos, _) = readerEnv()
        vm.open("1"); runCurrent()
        vm.loadNext(); runCurrent()
        vm.saveVisible(13, 7)
        assertEquals(ReadingPosition("1", 2, 3, 7), daos.forUser(null).position("1"))
    }
    @Test fun returningToTheSameTopicKeepsAppendedPages() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        vm.loadNext(); runCurrent()
        vm.open("1"); runCurrent()
        assertEquals(20, vm.state.value.items.size)
        assertEquals(2, client.postRequests.size)
    }
    @Test fun readerRetryUsesFailedPage() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, _, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        client.failPosts = true
        vm.load(page = 2); runCurrent()
        assertNotNull(vm.state.value.error)
        client.failPosts = false
        vm.load(); runCurrent()
        assertEquals(2, vm.state.value.data!!.page)
    }
    @Test fun returningToSameSearchDoesNotClearResults() = runTest(dispatcher) {
        val client = FakeClient()
        val vm = TopicsViewModel(client, SavedStateHandle())
        vm.search("query", "7"); runCurrent()
        vm.search("query", "7"); runCurrent()
        assertEquals(1, client.searchRequests)
    }
    @Test fun changingSearchScopeResetsAndRestoresOnlyMatchingPages() = runTest(dispatcher) {
        val client = FakeClient()
        val saved = SavedStateHandle()
        val vm = TopicsViewModel(client, saved)
        vm.search("query", "7"); runCurrent()
        vm.clearSearch()
        assertTrue(vm.state.value.items.isEmpty())
        vm.search("query", "8"); runCurrent()
        vm.load(); runCurrent()
        val restored = TopicsViewModel(client, saved)
        restored.search("query", "8"); runCurrent()
        assertEquals(2, restored.state.value.page)
        assertEquals(2, restored.state.value.items.size)
        assertEquals(listOf("7", "8", "8", "8", "8"), client.searchScopes.map { it.first })
    }
    @Test fun readerPositionAndLocalFavoritesArePersisted() = runTest(dispatcher) {
        val daos = FakeDaoProvider().apply { forUser(null).savePosition(ReadingPosition("1", 3, 2, 10)) }
        val (vm, _, _) = readerEnv(daos = daos)
        vm.open("1"); runCurrent()
        assertEquals(3, vm.state.value.data!!.page)
        assertEquals(2, vm.state.value.position!!.index)
        vm.savePosition(3, 4, 12)
        assertEquals(ReadingPosition("1", 3, 4, 12), daos.forUser(null).position("1"))
        vm.toggleFavorite(); runCurrent()
        assertEquals("1", daos.forUser(null).favorites.value.single().topicId)
    }
    @Test fun processRestorationReloadsPreviouslyLoadedTopicPages() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val first = TopicsViewModel(FakeClient(), saved)
        first.openForum("7", null); runCurrent()
        first.load(); runCurrent()
        assertEquals(listOf("1", "2"), first.state.value.items.map { it.id })
        val restored = TopicsViewModel(FakeClient(), saved)
        restored.openForum("7", null); runCurrent()
        assertEquals(listOf("1", "2"), restored.state.value.items.map { it.id })
        assertEquals(2, restored.state.value.page)
    }
    @Test fun authorFilterDoesNotOverwriteNormalReadingPosition() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, daos, _) = readerEnv(client = client)
        vm.open("1"); runCurrent()
        vm.savePosition(1, 4, 20)
        vm.load(page = 1, authorOnly = true); runCurrent()
        assertEquals("7", client.postRequests.last().second)
        vm.savePosition(1, 0, 0)
        assertEquals(ReadingPosition("1", 1, 4, 20), daos.forUser(null).position("1"))
    }
    @Test fun reopeningSameReaderKeepsLatestPositionAndRejectsOtherTopicCallbacks() = runTest(dispatcher) {
        val (vm, daos, _) = readerEnv()
        vm.open("1"); runCurrent()
        vm.savePosition(1, 4, 20)
        vm.open("1"); runCurrent()
        assertEquals(ReadingPosition("1", 1, 4, 20), vm.state.value.position)
        vm.open("2"); runCurrent()
        vm.savePosition(1, 8, 60, topicId = "1")
        assertNull(daos.forUser(null).position("2"))
        assertEquals(ReadingPosition("1", 1, 4, 20), daos.forUser(null).position("1"))
    }
    @Test fun favoriteToggleReadsPersistentMembershipNotAnUncollectedFlow() = runTest(dispatcher) {
        val daos = FakeDaoProvider().apply { forUser(null).saveFavorite(LocalFavorite("1", "Original")) }
        val (vm, _, _) = readerEnv(daos = daos)
        vm.open("1"); runCurrent()
        vm.toggleFavorite(); runCurrent()
        assertTrue(daos.forUser(null).favorites.value.isEmpty())
    }
    @Test fun refreshFailureRetainsTopicsAndPage() = runTest(dispatcher) {
        val client = FakeClient()
        val vm = TopicsViewModel(client, SavedStateHandle())
        vm.openForum("7", null); runCurrent()
        client.failTopics = true
        vm.load(true); runCurrent()
        assertEquals("1", vm.state.value.items.single().id)
        assertEquals(1, vm.state.value.page)
        assertNotNull(vm.state.value.error)
    }
    @Test fun guestAndAccountLocalDataStayIsolatedAcrossLoginSwitchAndLogout() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val browser = FakeBrowserCookies()
        val daos = FakeDaoProvider()
        val manager = AccountManager(sessions, browser).also { it.initialize() }
        val vm = ReaderViewModel(FakeClient(), daos, sessions, manager)

        vm.open("1"); runCurrent()
        vm.savePosition(1, 2, 10)
        vm.toggleFavorite(); runCurrent()
        assertEquals(1, daos.forUser(null).favorites.value.size)

        val attempt7 = manager.beginLogin()
        browser.cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=token77"
        assertTrue(manager.captureAndSave(attempt7, LOGIN_URL))
        assertTrue(browser.cookies.isEmpty())
        assertEquals("77", manager.state.value.userId)
        assertTrue(daos.forUser("77").favorites.value.isEmpty())
        assertNull(daos.forUser("77").position("1"))

        val vm77 = ReaderViewModel(FakeClient(), daos, sessions, manager)
        vm77.open("1"); runCurrent()
        vm77.load(page = 2); runCurrent()
        vm77.savePosition(2, 5, 30)
        vm77.toggleFavorite(); runCurrent()
        assertEquals(ReadingPosition("1", 2, 5, 30), daos.forUser("77").position("1"))
        assertEquals(ReadingPosition("1", 1, 2, 10), daos.forUser(null).position("1"))

        val attempt88 = manager.beginLogin()
        browser.cookies[LOGIN_URL] = "ngaPassportUid=88; ngaPassportCid=token88"
        assertTrue(manager.captureAndSave(attempt88, LOGIN_URL))
        assertEquals("88", manager.state.value.userId)
        assertNull(daos.forUser("88").position("1"))

        manager.switchAccount("77")
        assertEquals("77", manager.state.value.userId)
        manager.logout()
        assertEquals("88", manager.state.value.accounts.single())
        assertNull(manager.state.value.userId)
        assertEquals(1, daos.forUser(null).favorites.value.size)
    }
    @Test fun staleReaderCallbacksCannotWriteIntoNewAccount() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val browser = FakeBrowserCookies()
        val daos = FakeDaoProvider()
        val manager = AccountManager(sessions, browser).also { it.initialize() }
        val oldReader = ReaderViewModel(FakeClient(), daos, sessions, manager)
        oldReader.open("1"); runCurrent()
        val attempt = manager.beginLogin()
        browser.cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=token77"
        assertTrue(manager.captureAndSave(attempt, LOGIN_URL))
        assertTrue(runCatching { oldReader.savePosition(1, 8, 20) }.exceptionOrNull() is CancellationException)
        oldReader.toggleFavorite(); runCurrent()
        assertNull(daos.forUser("77").position("1"))
        assertTrue(daos.forUser("77").favorites.value.isEmpty())
    }
    @Test fun untrustedOrStaleLoginCaptureIsRejected() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val browser = FakeBrowserCookies()
        val manager = AccountManager(sessions, browser).also { it.initialize() }
        val attempt = manager.beginLogin()
        browser.cookies["https://evil.example/login"] = "ngaPassportUid=77; ngaPassportCid=token77"
        assertFalse(manager.captureAndSave(attempt, "https://evil.example/login"))
        assertNull(manager.state.value.userId)

        browser.cookies[LOGIN_URL] = "ngaPassportUid=77; ngaPassportCid=token77"
        sessions.saveSession(NgaSession("99", "other"))
        assertFalse(manager.captureAndSave(attempt, LOGIN_URL))
        assertEquals("99", sessions.snapshot().session!!.userId)
    }

    @Test fun filterByArbitraryFloorAuthorAndClear() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val daos = FakeDaoProvider()
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        val client = FakeClient()
        val vm = ReaderViewModel(client, daos, sessions, accounts)
        vm.open("1"); runCurrent()
        assertFalse(vm.state.value.authorOnly)

        vm.load(page = 1, filterAuthorId = "88", filterAuthorName = "Responder"); runCurrent()
        assertTrue(vm.state.value.authorOnly)
        assertEquals("88", vm.state.value.filterAuthorId)
        assertEquals("Responder", vm.state.value.filterAuthorName)
        assertEquals(1 to "88", client.postRequests.last())

        vm.loadNext(); runCurrent()
        assertEquals(2 to "88", client.postRequests.last())

        vm.load(page = 1, clearAuthorFilter = true); runCurrent()
        assertFalse(vm.state.value.authorOnly)
        assertNull(vm.state.value.filterAuthorId)
        assertEquals(1 to null, client.postRequests.last())
    }

    @Test fun readerRecordsTopicReadStateAndAuthorFilterPreservesReplyBaseline() = runTest(dispatcher) {
        val sessions = MemorySessionStore()
        val daos = FakeDaoProvider()
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        var page1Total = 16
        var page2Total = 20
        val client = object : NgaClient by FakeClient() {
            override suspend fun getPosts(topicId: String, page: Int, authorId: String?): PostPage {
                if (authorId != null) {
                    return PostPage(
                        items = listOf(Post("a1", 0, "OP", authorId, "", "", listOf(ContentBlock.Text("Filtered")))),
                        title = "Topic",
                        authorId = authorId,
                        page = page,
                        total = 2,
                        hasMore = false,
                    )
                }
                val total = if (page == 1) page1Total else page2Total
                return PostPage(
                    items = listOf(Post("p$page", (page - 1) * 10, "Author", "7", "", "", listOf(ContentBlock.Text("Page $page")))),
                    title = "Topic",
                    authorId = "7",
                    page = page,
                    total = total,
                    hasMore = page == 1,
                )
            }
        }
        val vm = ReaderViewModel(client, daos, sessions, accounts)
        vm.open("100"); runCurrent()
        assertEquals(15, daos.forUser(null).topicReadState("100")?.lastReadReplies)

        vm.loadNext(); runCurrent()
        assertEquals(19, daos.forUser(null).topicReadState("100")?.lastReadReplies)

        vm.load(page = 1, authorOnly = true); runCurrent()
        assertEquals(19, daos.forUser(null).topicReadState("100")?.lastReadReplies)
    }

    @Test fun recommendedSortReloadsRestoresAndHidesEntryOnlyAfterConfirmedEmptyPage() = runTest(dispatcher) {
        val sessions = MemorySessionStore().apply { saveSession(NgaSession("7", "test-token")) }
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        val calls = mutableListOf<Triple<String, Int, TopicSort>>()
        var emptyDigestForForum7 = false
        var failDigest = false
        val client = object : NgaClient by FakeClient() {
            override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage {
                calls += Triple(forumId, page, sort)
                if (sort == TopicSort.RECOMMENDED && failDigest) throw NgaException.Network()
                if (sort == TopicSort.RECOMMENDED && forumId == "7" && emptyDigestForForum7) {
                    return TopicPage(emptyList(), page, 0, false)
                }
                return TopicPage(listOf(Topic("$forumId-$sort-$page", "Title", "Author", "7")), page, 35, false)
            }
        }
        val saved = SavedStateHandle()
        val vm = dev.nagi.app.viewmodel.TopicsViewModel(client, saved, accounts)
        vm.openForum("7", null); runCurrent()
        assertEquals(TopicSort.NEWEST, vm.sort.value)
        assertTrue(vm.recommendAvailable.value)

        failDigest = true
        vm.changeSort(TopicSort.RECOMMENDED); runCurrent()
        assertNotNull(vm.state.value.error)
        assertTrue(vm.recommendAvailable.value)

        failDigest = false
        vm.load(true); runCurrent()
        assertNull(vm.state.value.error)
        assertEquals(TopicSort.RECOMMENDED, vm.sort.value)
        assertEquals("RECOMMENDED", saved.get<String>("sort"))
        assertTrue(vm.recommendAvailable.value)

        val restored = dev.nagi.app.viewmodel.TopicsViewModel(client, saved, accounts)
        restored.openForum("7", null); runCurrent()
        assertEquals(TopicSort.RECOMMENDED, restored.sort.value)
        assertEquals(Triple("7", 1, TopicSort.RECOMMENDED), calls.last())

        emptyDigestForForum7 = true
        restored.load(true); runCurrent()
        assertTrue(restored.state.value.items.isEmpty())
        assertFalse(restored.recommendAvailable.value)

        restored.changeSort(TopicSort.NEWEST); runCurrent()
        assertFalse(restored.recommendAvailable.value)
        val countBeforeBlockedSwitch = calls.size
        restored.changeSort(TopicSort.RECOMMENDED); runCurrent()
        assertEquals(TopicSort.NEWEST, restored.sort.value)
        assertEquals(countBeforeBlockedSwitch, calls.size)

        restored.openForum("8", null); runCurrent()
        assertTrue(restored.recommendAvailable.value)
        restored.changeSort(TopicSort.RECOMMENDED); runCurrent()
        assertEquals(TopicSort.RECOMMENDED, restored.sort.value)

        restored.openForum("7", null); runCurrent()
        assertFalse(restored.recommendAvailable.value)
        assertEquals(TopicSort.NEWEST, restored.sort.value)

        accounts.logout(); runCurrent()
        assertTrue(restored.recommendAvailable.value)
    }

    @Test fun shareCardUsesCachedMainPostOnPageOneAndFetchesOnDemandFromLaterPages() = runTest(dispatcher) {
        val client = FakeClient()
        val (vm, daos, accounts) = readerEnv(client = client)
        vm.open("42"); runCurrent()
        assertEquals(1, client.postRequests.size)
        assertNotNull(vm.state.value.mainPost)

        vm.openShareCard()
        assertTrue(vm.shareCard.value.open)
        assertFalse(vm.shareCard.value.loading)
        assertEquals(1, client.postRequests.size)
        vm.closeShareCard()

        daos.forUser(null).savePosition(ReadingPosition("43", page = 3, index = 0, offset = 0, updatedAt = 1L))
        vm.open("43"); runCurrent()
        assertEquals(3, vm.state.value.data?.page)
        assertNull(vm.state.value.mainPost)
        val countBeforeShare = client.postRequests.size

        client.failPosts = true
        vm.openShareCard(); runCurrent()
        assertTrue(vm.shareCard.value.open)
        assertNotNull(vm.shareCard.value.error)
        assertEquals(3, vm.state.value.data?.page)

        client.failPosts = false
        vm.retryShareCard(); runCurrent()
        assertTrue(vm.shareCard.value.open)
        assertFalse(vm.shareCard.value.loading)
        assertNull(vm.shareCard.value.error)
        assertEquals(0, vm.state.value.mainPost?.floor)
        assertEquals(3, vm.state.value.data?.page)
        assertEquals(countBeforeShare + 2, client.postRequests.size)

        accounts.logout(); runCurrent()
        assertFalse(vm.shareCard.value.open)
    }

    @Test fun savePositionSkipsDuplicateWriteWhenUnchanged() = runTest(dispatcher) {
        val sessions = MemorySessionStore().apply { saveSession(NgaSession("7", "test")) }
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        var positionWrites = 0
        val dao = object : ReadingDao by FakeDao() {
            override suspend fun savePosition(item: ReadingPosition) {
                positionWrites++
                upsertPosition(item)
            }
        }
        val provider = object : ReadingDaoProvider { override fun forUser(userId: String?) = dao }
        val vm = ReaderViewModel(FakeClient(), provider, sessions, accounts)
        vm.open("42"); runCurrent()
        positionWrites = 0
        vm.savePosition(1, 2, 120, topicId = "42")
        vm.savePosition(1, 2, 120, topicId = "42")
        assertEquals(1, positionWrites)
        vm.savePosition(1, 2, 180, topicId = "42")
        assertEquals(2, positionWrites)
    }

    @Test fun topicsPaginationDeduplicatesIncrementallyAcrossPages() = runTest(dispatcher) {
        val sessions = MemorySessionStore().apply { saveSession(NgaSession("7", "test")) }
        val accounts = AccountManager(sessions, FakeBrowserCookies()).also { it.initialize() }
        val client = object : NgaClient by FakeClient() {
            override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage =
                when (page) {
                    1 -> TopicPage(listOf(Topic("1", "T1", "A", "7"), Topic("2", "T2", "A", "7")), 1, 4, true)
                    else -> TopicPage(listOf(Topic("2", "T2", "A", "7"), Topic("3", "T3", "A", "7")), 2, 4, false)
                }
        }
        val vm = TopicsViewModel(client, SavedStateHandle(), accounts)
        vm.openForum("7", null); runCurrent()
        vm.load(false); runCurrent()
        assertEquals(listOf("1", "2", "3"), vm.state.value.items.map { it.id })
    }
}

class FakeClient : NgaClient {
    var failPosts = false
    var failTopics = false
    var searchRequests = 0
    val searchScopes = mutableListOf<Pair<String?, String?>>()
    val postRequests = mutableListOf<Pair<Int, String?>>()
    override suspend fun getForums() = listOf(
        Forum("7", "Forum", "Category", "Group"),
        Forum("7", "Collection", "Category", "Group", collectionId = "99"),
    )
    override suspend fun getTopics(forumId: String, page: Int, collectionId: String?, sort: TopicSort): TopicPage {
        if (failTopics) throw NgaException.Network()
        return TopicPage(listOf(Topic("$page", "Title $page", "Author", "7")), page, 100, page < 3)
    }
    override suspend fun getPosts(topicId: String, page: Int, authorId: String?): PostPage {
        postRequests += page to authorId
        if (failPosts) throw NgaException.Network()
        return PostPage(List(10) { Post("$page:$it", (page - 1) * 30 + it, "Author", "7", "", "2026-01-01", listOf(ContentBlock.Text("Post $it"))) }, "Topic", "7", page, 100, page < 4, 30, 4)
    }
    override suspend fun searchTopics(keyword: String, forumId: String?, page: Int, collectionId: String?): TopicPage {
        searchRequests++
        searchScopes += forumId to collectionId
        return getTopics(forumId ?: "0", page, collectionId, TopicSort.LAST_ACTIVE)
    }
    override suspend fun getPostPage(reference: PostReference): PostPage = error("Unused reference")
    override suspend fun findUser(username: String) = NgaUser("7", username, "", 1)
    override suspend fun getUser(userId: String) = NgaUser(userId, "User", "", 1)
    override suspend fun getUserTopics(userId: String, page: Int) = TopicPage(emptyList(), page, 0, false)
    override suspend fun getUserReplies(userId: String, page: Int) = UserReplyPage(emptyList(), page, false)
    override suspend fun getNotifications(since: Long) = emptyList<CommunityItem>()
    override suspend fun getPrivateMessages(page: Int) = emptyList<CommunityItem>()
    override suspend fun getMessageConversations(page: Int): MessageConversationPage = error("Unused")
    override suspend fun getMessagePosts(conversationId: String, page: Int): MessagePostPage = error("Unused")
    override suspend fun sendMessage(request: MessageRequest): WriteResult = error("Unused")
    override suspend fun ratePost(topicId: String, postId: String, rating: PostRating): WriteResult = error("Unused")
    override suspend fun preparePublish(target: PublishTarget): PublishPreparation = error("Unused")
    override suspend fun publish(request: PublishRequest): WriteResult = WriteResult.Unconfirmed()
}

class FakeDao : ReadingDao {
    private val userTags = MutableStateFlow<List<LocalUserTag>>(emptyList())
    override fun userTags(): Flow<List<LocalUserTag>> = userTags
    override suspend fun saveUserTag(tag: LocalUserTag) { userTags.update { it.filterNot { old -> old.userId == tag.userId } + tag } }
    override suspend fun removeUserTag(userId: String) { userTags.update { it.filterNot { tag -> tag.userId == userId } } }
    private val notifications = MutableStateFlow<List<LocalNotification>>(emptyList())
    override fun notifications(): Flow<List<LocalNotification>> = notifications
    override suspend fun insertNotifications(items: List<LocalNotification>): List<Long> {
        val current = notifications.value.toMutableList()
        return items.map { item ->
            if (current.any { it.id == item.id }) -1L
            else {
                current += item
                notifications.value = current.sortedWith(compareByDescending<LocalNotification> { it.createdAt }.thenBy { it.id })
                1L
            }
        }
    }
    override suspend fun updateNotificationMetadata(
        id: String,
        title: String,
        summary: String,
        actor: String,
        topicId: String,
        postId: String,
        createdAt: Long,
        privateMessage: Boolean,
    ) {
        notifications.update { old ->
            old.map { existing ->
                if (existing.id == id) existing.copy(
                    title = title, summary = summary, actor = actor,
                    topicId = topicId, postId = postId, createdAt = createdAt, privateMessage = privateMessage,
                ) else existing
            }.sortedWith(compareByDescending<LocalNotification> { it.createdAt }.thenBy { it.id })
        }
    }
    override suspend fun notificationCount(): Int = notifications.value.size
    override suspend fun pruneNotifications(limit: Int) {
        notifications.update { old ->
            old.sortedWith(compareByDescending<LocalNotification> { it.createdAt }.thenBy { it.id }).take(limit)
        }
    }
    override suspend fun receiveNotifications(items: List<LocalNotification>) {
        notifications.update { old ->
            val byId = old.associateBy { it.id }.toMutableMap()
            items.forEach { item ->
                val existing = byId[item.id]
                byId[item.id] = if (existing == null) item else item.copy(read = existing.read)
            }
            val sorted = byId.values.sortedWith(compareByDescending<LocalNotification> { it.createdAt }.thenBy { it.id })
            if (sorted.size > PRUNE_NOTIFICATIONS_TRIGGER) sorted.take(MAX_NOTIFICATIONS) else sorted
        }
    }
    override suspend fun readNotifications(ids: List<String>) {
        notifications.update { old -> old.map { if (it.id in ids) it.copy(read = true) else it } }
    }
    val history = MutableStateFlow<List<ReadingHistory>>(emptyList())
    override fun history(): Flow<List<ReadingHistory>> = history
    override suspend fun historyCount(): Int = history.value.size
    override suspend fun historyTitle(id: String): String? = history.value.firstOrNull { it.topicId == id }?.title
    override suspend fun upsertHistory(item: ReadingHistory) {
        history.update { old -> (old.filterNot { it.topicId == item.topicId } + item).sortedWith(compareByDescending<ReadingHistory> { it.viewedAt }.thenBy { it.topicId }) }
    }
    override suspend fun pruneHistory(limit: Int) {
        history.update { old -> old.sortedWith(compareByDescending<ReadingHistory> { it.viewedAt }.thenBy { it.topicId }).take(limit) }
    }
    override suspend fun saveHistory(item: ReadingHistory) {
        upsertHistory(item)
        pruneHistory()
    }
    override suspend fun removeHistory(topicId: String) {
        history.update { old -> old.filterNot { it.topicId == topicId } }
    }
    override suspend fun clearHistory() {
        history.value = emptyList()
    }
    val favorites = MutableStateFlow<List<LocalFavorite>>(emptyList())
    val forumFavorites = MutableStateFlow<List<LocalForumFavorite>>(emptyList())
    val cloudForumFavoriteOrders = MutableStateFlow<List<CloudForumFavoriteOrder>>(emptyList())
    private val positions = mutableMapOf<String, ReadingPosition>()
    private val readStates = MutableStateFlow<Map<String, TopicReadState>>(emptyMap())
    override fun favorites(): Flow<List<LocalFavorite>> = favorites
    override suspend fun favorite(id: String): LocalFavorite? = favorites.value.firstOrNull { it.topicId == id }
    override suspend fun saveFavorite(item: LocalFavorite) { favorites.update { old -> old.filterNot { it.topicId == item.topicId } + item } }
    override suspend fun removeFavorite(id: String) { favorites.update { it.filterNot { item -> item.topicId == id } } }
    override fun forumFavorites(): Flow<List<LocalForumFavorite>> = forumFavorites
    override suspend fun forumFavorite(key: String): LocalForumFavorite? = forumFavorites.value.firstOrNull { it.forumKey == key }
    override suspend fun saveForumFavorite(item: LocalForumFavorite) { forumFavorites.update { old -> old.filterNot { it.forumKey == item.forumKey } + item } }
    override suspend fun removeForumFavorite(key: String) { forumFavorites.update { it.filterNot { item -> item.forumKey == key } } }
    override fun cloudForumFavoriteOrders(): Flow<List<CloudForumFavoriteOrder>> = cloudForumFavoriteOrders
    override suspend fun insertCloudForumFavoriteOrders(items: List<CloudForumFavoriteOrder>) {
        cloudForumFavoriteOrders.update { old ->
            val byKey = old.associateBy { it.forumKey }.toMutableMap()
            items.forEach { byKey[it.forumKey] = it }
            byKey.values.sortedBy { it.sortOrder }
        }
    }
    override suspend fun clearCloudForumFavoriteOrders() {
        cloudForumFavoriteOrders.value = emptyList()
    }
    override suspend fun replaceCloudForumFavoriteOrders(keys: List<String>) {
        cloudForumFavoriteOrders.value = keys.distinct().mapIndexed { index, key -> CloudForumFavoriteOrder(key, index) }
    }
    override suspend fun position(id: String): ReadingPosition? = positions[id]
    override suspend fun positionCount(): Int = positions.size
    override suspend fun upsertPosition(item: ReadingPosition) { positions[item.topicId] = item }
    override suspend fun prunePositions(limit: Int) {
        val favIds = favorites.value.mapTo(HashSet()) { it.topicId }
        val unfavorited = positions.values.filter { it.topicId !in favIds }
            .sortedWith(compareByDescending<ReadingPosition> { it.updatedAt }.thenBy { it.topicId })
        unfavorited.drop(limit).forEach { positions.remove(it.topicId) }
    }
    override suspend fun savePosition(item: ReadingPosition) {
        upsertPosition(item)
        prunePositions()
    }
    override suspend fun clearUnfavoritedPositions() {
        val favIds = favorites.value.mapTo(HashSet()) { it.topicId }
        positions.keys.removeAll { it !in favIds }
    }
    override fun topicReadStates(): Flow<List<TopicReadState>> = readStates.map { it.values.toList() }
    override suspend fun topicReadStateCount(): Int = readStates.value.size
    override suspend fun topicReadState(id: String): TopicReadState? = readStates.value[id]
    override suspend fun upsertTopicReadState(item: TopicReadState) {
        readStates.update { it + (item.topicId to item) }
    }
    override suspend fun pruneTopicReadStates(limit: Int) {
        val favIds = favorites.value.mapTo(HashSet()) { it.topicId }
        readStates.update { current ->
            val unfavorited = current.values.filter { it.topicId !in favIds }
                .sortedWith(compareByDescending<TopicReadState> { it.lastReadAt }.thenBy { it.topicId })
            val dropIds = unfavorited.drop(limit).mapTo(HashSet()) { it.topicId }
            current.filterKeys { it !in dropIds }
        }
    }
    override suspend fun recordTopicRead(topicId: String, knownReplies: Int?, readAtSeconds: Long) {
        val existing = topicReadState(topicId)
        val mergedReplies = when {
            knownReplies != null && knownReplies >= 0 -> knownReplies
            else -> existing?.lastReadReplies ?: -1
        }
        val mergedAt = maxOf(existing?.lastReadAt ?: 0L, readAtSeconds)
        upsertTopicReadState(TopicReadState(topicId, mergedReplies, mergedAt))
        pruneTopicReadStates()
    }
    override suspend fun clearUnfavoritedReadStates() {
        val favIds = favorites.value.mapTo(HashSet()) { it.topicId }
        readStates.update { current -> current.filterKeys { it in favIds } }
    }
    private val recentSmiles = MutableStateFlow<List<RecentSmileEntity>>(emptyList())
    override suspend fun recentSmileCount(): Int = recentSmiles.value.size
    override fun recentSmiles(limit: Int): Flow<List<RecentSmileEntity>> =
        recentSmiles.map { list ->
            list.sortedWith(compareByDescending<RecentSmileEntity> { it.usedAt }.thenBy { it.smileKey }).take(limit)
        }
    override suspend fun upsertRecentSmile(item: RecentSmileEntity) {
        recentSmiles.update { old ->
            (old.filterNot { it.smileKey == item.smileKey } + item)
                .sortedWith(compareByDescending<RecentSmileEntity> { it.usedAt }.thenBy { it.smileKey })
        }
    }
    override suspend fun pruneRecentSmiles(limit: Int) {
        recentSmiles.update { old ->
            old.sortedWith(compareByDescending<RecentSmileEntity> { it.usedAt }.thenBy { it.smileKey }).take(limit)
        }
    }
    override suspend fun clearRecentSmiles() {
        recentSmiles.value = emptyList()
    }
}

class FakeDaoProvider : ReadingDaoProvider {
    private val map = mutableMapOf<String?, FakeDao>()
    override fun forUser(userId: String?): FakeDao = map.getOrPut(userId) { FakeDao() }
}

class FakeBrowserCookies : BrowserCookies {
    val cookies = mutableMapOf<String, String>()
    override suspend fun read(url: String): String? {
        require(isTrustedLoginUrl(url))
        return cookies[url]
    }
    override suspend fun clear() { cookies.clear() }
}

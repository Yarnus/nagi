package dev.nagi.sdk

import org.junit.Assert.*
import org.junit.Test

class NotificationProfileTest {
    @Test fun missingReadFlagDoesNotInventUnread() {
        val item = NgaParser.community("""{"data":{"0":{"id":1,"tid":2,"subject":"Test"}}}""").single()
        assertFalse(item.unread)
        assertFalse(item.unreadKnown)
        assertNull(NgaParser.notifications("""{"data":{"0":{"id":1,"tid":2}}}""").unreadCount)
    }

    @Test fun emptyStringFeedHasNoItemsOrInventedUnreadCount() {
        val feed = NgaParser.notifications("""{"data":{"0":""},"time":1}""")
        assertTrue(feed.items.isEmpty())
        assertNull(feed.unreadCount)
    }

    @Test fun numericEnvelopeUsesAggregateNotGuessedPerItemUnread() {
        val feed = NgaParser.notifications("""{"data":{"0":{"unread":3,"0":[{"0":1,"1":7,"2":"Actor","5":"Title","6":123,"7":456,"9":42}],"1":[{"0":2,"1":8,"2":"Sender"}]}}}""")
        assertEquals(3, feed.unreadCount)
        assertEquals(2, feed.items.size)
        assertEquals("123", feed.items.first().topicId)
        assertEquals("456", feed.items.first().postId)
        assertTrue(feed.items.none { it.unreadKnown || it.unread })
    }

    @Test fun systemGroupIsRetainedAndMessageTargetsAreNotTopics() {
        val feed = NgaParser.notifications("""{"data":{"0":{"unread":2,"2":[{"0":13,"1":7,"2":"Actor","5":"Report","6":123,"7":456,"9":42},{"0":10,"1":8,"2":"System","6":999,"9":43}]}}}""")
        assertEquals(2, feed.items.size)
        assertEquals("123", feed.items.first().topicId)
        assertTrue(feed.items.last().privateMessage)
        assertEquals("", feed.items.last().topicId)
        assertTrue(feed.items.none { it.unreadKnown })
        assertThrows(NgaException.Protocol::class.java) {
            NgaParser.notifications("""{"data":{"0":{"unread":1,"2":"bad"}}}""")
        }
    }

    @Test fun systemGroupWithoutActorFieldsIsRetained() {
        val feed = NgaParser.notifications(
            """{"data":{"0":{"unread":1,"0":[{"0":2,"1":7,"2":"Actor","5":"Reply","6":123,"7":456,"9":42}],"2":[{"0":17,"3":99,"5":"Topic Liked","6":123,"7":456,"9":43,"10":1},{"0":17,"3":99,"5":"Whole Topic","6":124,"9":44,"10":1},{"0":16,"5":"Watch","6":777,"9":45}]}}}"""
        )
        assertEquals(1, feed.unreadCount)
        assertEquals(4, feed.items.size)
        assertEquals("Actor", feed.items.first().actor)
        assertEquals("回复了你的回复", feed.items.first().summary)
        val postVote = feed.items[1]
        assertEquals("", postVote.actor)
        assertEquals("Topic Liked", postVote.title)
        assertEquals("有人赞或踩了你的回复", postVote.summary)
        assertEquals("123", postVote.topicId)
        assertEquals("456", postVote.postId)
        assertFalse(postVote.privateMessage)
        val topicVote = feed.items[2]
        assertEquals("有人赞或踩了你的主题", topicVote.summary)
        assertEquals("124", topicVote.topicId)
        assertEquals("", topicVote.postId)
        val keywordWatch = feed.items[3]
        assertEquals("触发了关键词监视", keywordWatch.summary)
        assertEquals("", keywordWatch.topicId)
        assertEquals("", keywordWatch.postId)
        assertEquals(
            "有人赞或踩了你的回复",
            NgaNotifications.resolveLegacySummary("2:17::48008446:889402309:1796024565", "社区通知", "889402309", false),
        )
        assertEquals(
            "有人赞或踩了你的回复",
            NgaNotifications.resolveLegacySummary("2:17::48008446:889402309:1796024565", "你在主题中的回复获得了赞或踩", "889402309", false),
        )
        assertEquals(
            "回复了你的回复",
            NgaNotifications.resolveLegacySummary("0:2:67275902:48008446:889404094:1796024565", "社区通知", "889404094", false),
        )
    }

    @Test fun explicitFlagsEmptyFeedsAndUnknownCounts() {
        val feed = NgaParser.notifications("""{"data":{"0":{"id":1,"read":0},"1":{"id":2,"read":1}}}""")
        assertEquals(1, feed.unreadCount)
        assertEquals(0, NgaParser.notifications("""{"data":{"0":{"unread":0,"0":[],"1":[]}}}""").unreadCount)
        assertNull(NgaParser.notifications("""{"data":{"0":{"unread":-1,"0":[]}}}""").unreadCount)
        assertNull(NgaParser.notifications("""{"data":{"0":{"id":1,"read":"bad"}}}""").unreadCount)
    }

    @Test fun malformedNotificationGroupsAndUnknownPayloadsAreNotEmptySuccess() {
        listOf(
            """{"data":{"0":{"unread":2,"0":"bad"}}}""",
            """{"data":{"0":{"unread":2,"0":[1]}}}""",
            """{"data":{"unexpected":"value"}}""",
            """{"data":{"0":"unexpected"}}""",
            """{"data":{"0":" "}}""",
            """{"data":{"0":null}}""",
            """{"data":{"0":0}}""",
            """{"data":{"0":"","unexpected":"value"}}""",
        ).forEach { raw -> assertThrows(NgaException.Protocol::class.java) { NgaParser.notifications(raw) } }
    }

    @Test fun typedFeedRetainsServerCountAndUsesAuthenticatedRead() = kotlinx.coroutines.runBlocking {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":{"0":{"unread":5,"0":[],"1":[]}}}"""))
            val store = MemorySessionStore().apply { saveSession(NgaSession("7", "test")) }
            val client = HttpNgaClient(server.url("/"), store)
            assertEquals(5, client.getNotificationFeed().unreadCount)
            val request = server.takeRequest()
            assertEquals("noti", request.requestUrl!!.queryParameter("__lib"))
            assertEquals("0", request.requestUrl!!.queryParameter("time_limit"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun authenticatedEmptyStringFeedDoesNotFailAsMalformed() = kotlinx.coroutines.runBlocking {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":{0:""},"time":1}"""))
            val store = MemorySessionStore().apply { saveSession(NgaSession("7", "test")) }
            val client = HttpNgaClient(server.url("/"), store)
            val feed = client.getNotificationFeed()
            assertTrue(feed.items.isEmpty())
            assertNull(feed.unreadCount)
            assertEquals(1, server.requestCount)
            assertEquals("0", server.takeRequest().requestUrl!!.queryParameter("time_limit"))
        }
    }

    @Test fun profileOptionalFieldsAreTypedAndIdentityMustMatch() {
        val user = NgaParser.user("""{"data":{"0":{"uid":7,"username":"User","ipLoc":" 上海 ","regdate":"1000000000","sign":"[b]Hello[/b]"}}}""", "7")
        assertEquals("上海", user.ipLocation)
        assertEquals(1000000000L, user.registeredAt)
        assertEquals("Hello", (user.signature.single() as ContentBlock.Text).value)
        val missing = NgaParser.user("""{"data":{"0":{"uid":7,"username":"User","ipLoc":{},"regdate":-1,"sign":null}}}""", "7")
        assertNull(missing.ipLocation)
        assertNull(missing.registeredAt)
        assertTrue(missing.signature.isEmpty())
        assertThrows(NgaException.Protocol::class.java) { NgaParser.user("""{"data":{"uid":8,"username":"Other"}}""", "7") }
    }
}

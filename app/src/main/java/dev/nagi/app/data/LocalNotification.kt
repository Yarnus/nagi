package dev.nagi.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.nagi.sdk.CommunityItem
import dev.nagi.sdk.NgaNotifications

@Entity(
    tableName = "notifications",
    indices = [Index(value = ["createdAt", "id"])],
)
data class LocalNotification(
    @PrimaryKey val id: String,
    val title: String, val summary: String, val actor: String,
    val topicId: String, val postId: String, val createdAt: Long,
    val privateMessage: Boolean, val read: Boolean = false,
) {
    fun item() = CommunityItem(
        id = id,
        title = title,
        summary = NgaNotifications.resolveLegacySummary(id, summary, postId, privateMessage),
        actor = actor,
        topicId = topicId,
        postId = postId,
        createdAt = createdAt,
        unread = !read,
        unreadKnown = true,
        privateMessage = privateMessage,
    )

    companion object {
        fun received(item: CommunityItem) = LocalNotification(item.id, item.title, item.summary, item.actor,
            item.topicId, item.postId, item.createdAt, item.privateMessage)
    }
}

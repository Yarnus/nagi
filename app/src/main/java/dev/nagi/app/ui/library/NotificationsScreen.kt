package dev.nagi.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.nagi.app.ui.components.*
import dev.nagi.app.ui.theme.NagiThemeTokens
import dev.nagi.app.ui.theme.Space
import dev.nagi.app.ui.topic.formatTime
import dev.nagi.app.viewmodel.NotificationsState
import dev.nagi.sdk.CommunityItem

@Composable
fun NotificationsScreen(
    state: NotificationsState, back: () -> Unit, refresh: () -> Unit,
    login: () -> Unit, open: (CommunityItem) -> Unit, markAllRead: () -> Unit = {},
) {
    val colors = NagiThemeTokens.colors
    val typography = NagiThemeTokens.typography
    Column(Modifier.fillMaxSize()) {
        NagiHeader("通知", state.unreadCount?.let { "$it 条未读" } ?: "社区通知", back = back) {
            if (state.userId != null && state.items.any { it.unread }) {
                CapsuleButton(
                    text = "全部已读",
                    onClick = markAllRead,
                    icon = NagiIcons.Check,
                    style = CapsuleStyle.Neutral,
                )
            }
            ChromeIconButton(NagiIcons.Refresh, "刷新通知", onClick = refresh)
        }
        Column(Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 760.dp)) {
        if (state.userId == null) {
            Notice("请先登录 NGA", login)
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = Space.md, bottom = Space.md + safeBottomPadding())) {
                if (state.loading) item { LoadingLine() }
                state.error?.let { error -> item { Notice(error, refresh) } }
                if (state.loaded && !state.loading && state.items.isEmpty()) item { Notice("暂无通知") }
                items(state.items, key = { it.id }) { item ->
                    val navigable = item.hasTopicTarget || item.privateMessage
                    val headline = remember(item.actor, item.summary, item.unread, colors.textPrimary, colors.textSecondary) {
                        val action = item.summary.ifBlank { "社区通知" }
                        val primaryColor = if (item.unread) colors.textPrimary else colors.textSecondary
                        buildAnnotatedString {
                            if (item.actor.isNotBlank()) {
                                withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.Medium)) {
                                    append(item.actor)
                                }
                                append(" ")
                                withStyle(SpanStyle(color = colors.textSecondary)) {
                                    append(action)
                                }
                            } else {
                                withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.Medium)) {
                                    append(action)
                                }
                            }
                        }
                    }
                    FlatCard(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs)) {
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = navigable) { open(item) }
                                .semantics { stateDescription = if (item.unread) "未读" else "已读" }
                                .padding(Space.lg),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            EdgeAlignedMetaRow(
                                leading = { Text(headline, style = typography.bodyText) },
                                trailing = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (item.unread) GoldTagBadge("未读")
                                        if (item.createdAt > 0) {
                                            Text(formatTime(item.createdAt), style = typography.metadata, color = colors.textSecondary)
                                        }
                                    }
                                },
                            )
                            if (item.title.isNotBlank()) {
                                Text(
                                    text = item.title,
                                    style = typography.topicTitle,
                                    color = if (item.unread) colors.textPrimary else colors.textSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

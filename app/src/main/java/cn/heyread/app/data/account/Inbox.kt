package cn.heyread.app.data.account

import org.json.JSONObject

enum class InboxTab(val label: String, val listType: String?, val messageType: String? = null) {
  COMMENTS("评论", "0"),
  AWARDS("赞与奖励", "1"),
  MENTIONS("@我", "2", "16"),
  FOLLOWERS("新增关注", "2", "4"),
  NOTICES("系统通知", null),
}

data class InboxMessage(
  val id: String,
  val sender: String,
  val title: String,
  val text: String,
  val context: String,
  val time: String,
  val linkId: String?,
  val linkTitle: String,
)

data class InboxPage(val entries: List<InboxMessage>, val nextOffset: Int?)

internal fun parseInbox(body: JSONObject, tab: InboxTab, offset: Int): InboxPage {
  val notice = tab == InboxTab.NOTICES
  val rows = if (notice) body.getJSONArray("result")
    else body.getJSONObject("result").getJSONArray("messages")
  fun JSONObject.field(vararg keys: String): String =
    keys.firstNotNullOfOrNull { key ->
      when (val raw = opt(key)) {
        is String, is Number -> raw.toString().trim().takeIf { it.isNotEmpty() && it != "null" }
        else -> null
      }
    }.orEmpty()
  val messages = List(rows.length()) { i ->
    val row = rows.getJSONObject(i)
    val user = row.optJSONObject("user_a") ?: row.optJSONArray("user_as")?.optJSONObject(0)
    val sender = if (notice) row.field("sender_name") else user?.field("username").orEmpty()
    val link = row.optJSONObject("link")
    val linkId = if (notice) null else row.field("linkid").ifBlank { link?.field("linkid").orEmpty() }
      .takeIf { it.matches(Regex("[1-9][0-9]{0,18}")) }
    val title = row.field("title")
    val text = if (notice) row.field("text", "obj_content")
      else row.field("comment_a_text", "text", "description")
    val context = if (notice) row.field("obj_content") else row.field("comment_b_text")
    val linkTitle = row.field("link_title").ifBlank { link?.field("title").orEmpty() }
    val stamp = row.field("create_at", "timestamp")
    val time = stamp.toLongOrNull()?.takeIf { it in 1..9999999999999L }?.let {
      java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(if (it < 10000000000L) it * 1000 else it))
    } ?: stamp.take(32)
    InboxMessage(
      row.field("message_id", "id").ifBlank { "row-${offset + i}" },
      sender, title, text.takeUnless { it == title }.orEmpty(),
      context.takeUnless { it == text || it == title }.orEmpty(), time, linkId, linkTitle,
    )
  }
  return InboxPage(messages, if (rows.length() >= 30) offset + rows.length() else null)
}

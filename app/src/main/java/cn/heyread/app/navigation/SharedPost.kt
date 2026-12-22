package cn.heyread.app.navigation

import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.data.remote.DestinationTarget
import cn.heyread.app.data.remote.DestinationType
import cn.heyread.app.data.remote.ShareVerificationRequired
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal sealed interface HeyboxLink {
  data class Share(val token: String) : HeyboxLink
  data class ShareFailure(val reason: String) : HeyboxLink
  data class Post(val id: String) : HeyboxLink
  data class Destination(val target: DestinationTarget) : HeyboxLink
  data class Game(val appId: Int) : HeyboxLink
  data class Web(val url: HttpUrl) : HeyboxLink
}

private val webShare = Regex("/v[^/]*/bbs/app/api/web/share")
private val articlePath = Regex("/app/bbs/link/([^/]+)/?")
private val numericId = Regex("[1-9][0-9]{0,18}")

private val shareToken = Regex("[0-9a-fA-F]{12}")

private fun postLink(value: String?, fromShare: Boolean = false): HeyboxLink? = when {
  value == null -> null
  fromShare && shareToken.matches(value) -> HeyboxLink.Share(value)
  numericId.matches(value) -> HeyboxLink.Post(value)
  shareToken.matches(value) -> HeyboxLink.Share(value)
  else -> null
}

// Mobile share pages encode JSON as the authority. h_track.link_id is a tracking token.
private fun openLink(payload: String): HeyboxLink? {
  val json = try {
    Json.parseToJsonElement(payload) as? JsonObject ?: return null
  } catch (_: IllegalArgumentException) {
    return null
  }
  if ((json["protocol_type"] as? JsonPrimitive)?.content != "openLink") return null
  val link = json["link"] as? JsonObject ?: return null
  return postLink((link["linkid"] as? JsonPrimitive)?.content)
}


internal suspend fun HeyboxLink.Share.resolve(lookup: suspend (String) -> String): HeyboxLink =
  try {
    HeyboxLink.Post(lookup(token))
  } catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
  } catch (error: ShareVerificationRequired) {
    HeyboxLink.ShareFailure(error.reason)
  } catch (_: java.io.IOException) {
    HeyboxLink.ShareFailure("无法连接小黑盒，请检查网络后重试。")
  } catch (_: Exception) {
    // A numeric share token is still opaque when the lookup fails.
    this
  }

internal fun parseHeyboxLink(raw: String): HeyboxLink? {
  if (raw.length > 16384) return null
  if (raw.startsWith("https://", ignoreCase = true)) return raw.toHttpUrlOrNull()?.post()
  val uri = try {
    URI(raw)
  } catch (_: java.net.URISyntaxException) {
    return null
  }
  val host = uri.rawAuthority ?: return null
  if (!uri.scheme.equals("heybox", ignoreCase = true)) return null
  if (host.startsWith("%7B", ignoreCase = true)) {
    return openLink(uri.authority)
  }
  val query = HttpUrl.Builder().scheme("https").host("localhost").encodedQuery(uri.rawQuery).build()
  fun destination(type: DestinationType, key: String) =
    query.id(key)?.let { HeyboxLink.Destination(DestinationTarget(type, it)) }
  return when (host) {
    "link", "video", "rollRoom" -> postLink(query.queryParameterValues("link_id").singleOrNull())
    "newsTopic", "topic" -> destination(DestinationType.SECTION, "topic_id")
    "hashtag" -> destination(DestinationType.HASHTAG, "hashtag_id")
    "user" -> destination(DestinationType.USER, "user_id")
    "opengame" -> query.id("appid")?.toIntOrNull()?.let(HeyboxLink::Game)
    "c.xiaoheihe.cn" -> query.newBuilder().host(host).encodedPath(uri.rawPath.ifEmpty { "/" }).build().post()
    "web" -> {
      val url = query.queryParameterValues("url").singleOrNull()?.toHttpUrlOrNull() ?: return null
      if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
      url.post() ?: HeyboxLink.Web(url)
    }
    else -> null
  }
}

private fun HttpUrl.id(key: String) =
  queryParameterValues(key).singleOrNull()?.takeIf(numericId::matches)

private fun HttpUrl.post(): HeyboxLink? {
  if (port != 443 || username.isNotEmpty() || password.isNotEmpty()) return null
  val isShare = when (host) {
    "api.xiaoheihe.cn" -> webShare.matches(encodedPath)
    "c.xiaoheihe.cn" -> encodedPath == "/bbs/post_share" || webShare.matches(encodedPath)
    "www.xiaoheihe.cn" -> encodedPath == "/bbs/post_share"
    else -> false
  }
  if (isShare) return postLink(queryParameterValues("link_id").singleOrNull(), fromShare = true)
  if (host != "www.xiaoheihe.cn" && host != "xiaoheihe.cn") return null
  return postLink(articlePath.matchEntire(encodedPath)?.groupValues?.get(1))
}

internal fun externalStory(id: String) = Story(
  id = id,
  source = Source.HEYBOX,
  title = "",
  excerpt = "",
  body = "",
  author = "",
  date = "",
  url = "https://www.xiaoheihe.cn/app/bbs/link/$id",
)

internal fun Story.shareText(): String =
  listOfNotNull(title.takeIf(String::isNotBlank), url?.takeIf(String::isNotBlank)).joinToString("\n")


internal const val MAX_SHARED_TEXT = 16384
private val sharedUrl = Regex("""(?i)(?:https|heybox)://[^\s<>"，。！？；、【】《》「」“”]+""")

internal fun firstSharedLink(text: CharSequence?): String? {
  if (text == null || text.length > MAX_SHARED_TEXT) return null
  for (match in sharedUrl.findAll(text.toString())) {
    val candidate = match.value.trimEnd('.', ',', ';', ')', '）', ']', '】', '!', '?', '\'')
    when (parseHeyboxLink(candidate)) {
      null, is HeyboxLink.Web -> continue
      else -> return candidate
    }
  }
  return null
}

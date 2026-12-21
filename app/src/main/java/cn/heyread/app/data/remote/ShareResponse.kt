package cn.heyread.app.data.remote

import cn.heyread.app.data.model.ArticleBlock
import org.json.JSONObject

internal fun firstValue(json: JSONObject, vararg keys: String): String =
    keys
      .firstNotNullOfOrNull { key ->
        if (!json.has(key) || json.isNull(key)) null
        else
          when (val value = json.opt(key)) {
            is String ->
              value.takeIf { it.isNotBlank() && it.lowercase() !in setOf("null", "undefined") }
            is Number -> value.toString()
            else -> null
          }
      }
      .orEmpty()

internal fun detailTitle(current: String, vararg sources: JSONObject?): String =
  current.ifBlank {
    sources
      .filterNotNull()
      .firstNotNullOfOrNull { firstValue(it, "title").takeIf(String::isNotBlank) }
      .orEmpty()
  }

private fun String.httpsCoverOrNull(): String? =
  trim().takeIf {
    it.isNotBlank() &&
      it.lowercase() !in setOf("null", "undefined") &&
      it.startsWith("https://", ignoreCase = true)
  }

private fun firstHttpsField(json: JSONObject, vararg keys: String): String? =
  keys.firstNotNullOfOrNull { key ->
    if (!json.has(key) || json.isNull(key)) null
    else
      when (val value = json.opt(key)) {
        is String -> value.httpsCoverOrNull()
        is JSONObject -> firstHttpsField(value, "url", "origin_url", "src", "image_url", "thumb")
        else -> null
      }
  }

private fun firstHttpsImageList(json: JSONObject): String? {
  for (key in listOf("imgs", "images", "image_list")) {
    val rows = json.optJSONArray(key) ?: continue
    for (index in 0 until rows.length()) {
      val candidate =
        when (val item = rows.opt(index)) {
          is String -> item.httpsCoverOrNull()
          is JSONObject -> firstHttpsField(item, "url", "origin_url", "src", "image_url", "thumb")
          else -> null
        }
      if (candidate != null) return candidate
    }
  }
  return null
}

private fun firstBlockCover(blocks: List<ArticleBlock>): String? =
  blocks.firstNotNullOfOrNull { block ->
    when (block) {
      is ArticleBlock.Image ->
        block.url.httpsCoverOrNull() ?: block.originalUrl?.httpsCoverOrNull()
      is ArticleBlock.Video -> block.thumbnailUrl?.httpsCoverOrNull()
      is ArticleBlock.Quote -> firstBlockCover(block.blocks)
      else -> null
    }
  }

internal fun detailImage(
  current: String?,
  blocks: List<ArticleBlock>,
  vararg sources: JSONObject?,
): String? {
  current?.takeIf(String::isNotBlank)?.let { return it }
  val validSources = sources.filterNotNull()
  return validSources.firstNotNullOfOrNull { firstHttpsField(it, "cover", "cover_url") }
    ?: validSources.firstNotNullOfOrNull { firstHttpsField(it, "img", "image") }
    ?: validSources.firstNotNullOfOrNull(::firstHttpsImageList)
    ?: validSources.firstNotNullOfOrNull { firstHttpsField(it, "thumb", "thumb_url") }
    ?: validSources.firstNotNullOfOrNull { firstHttpsField(it, "video_thumb", "thumbnail", "poster") }
    ?: firstBlockCover(blocks)
}

internal const val SHARE_PATH = "/bbs/app/link/tree"

// Public link-tree query shared by URL resolution and guest post details.
internal fun publicLinkParams(id: String) = mapOf(
  "os_type" to "web",
  "app" to "heybox",
  "client_type" to "web",
  "version" to "999.0.4",
  "web_version" to "3.0",
  "x_client_type" to "web",
  "x_app" to "heybox_website",
  "heybox_id" to "-1",
  "x_os_type" to "Windows",
  "link_id" to id,
  "is_first" to "1",
  "page" to "1",
  "index" to "1",
  "limit" to "20",
  "owner_only" to "0",
)

internal class ShareVerificationRequired(
  val appId: String,
  val reason: String = "小黑盒要求验证，请打开原始分享链接",
) : IllegalStateException(reason)

// Keep each challenge tied to its original request and submit its receipt at most once.
internal suspend fun resolveVerifiedShare(
  params: Map<String, String>,
  verify: suspend (String) -> CaptchaCallbackResult,
  fetch: suspend (Map<String, String>) -> JSONObject,
): String {
  try {
    return parseShareId(fetch(params))
  } catch (challenge: ShareVerificationRequired) {
    val result = verify(challenge.appId)
    val proof = when (result) {
      CaptchaCallbackResult.Cancelled -> throw ShareVerificationRequired(challenge.appId, "已取消验证")
      is CaptchaCallbackResult.Failed -> throw ShareVerificationRequired(challenge.appId, result.message)
      is CaptchaCallbackResult.Completed -> result.proof
    }
    if (!proof.consumeOnce()) throw ShareVerificationRequired(challenge.appId, "验证码已失效，请重新打开链接")
    val confirmed = params + mapOf(
      "captcha_type" to "confirm",
      "ticket" to proof.ticket,
      "randstr" to proof.randstr,
    )
    try {
      return parseShareId(fetch(confirmed))
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (_: ShareVerificationRequired) {
      throw ShareVerificationRequired(challenge.appId, "小黑盒仍要求验证，请稍后再试")
    } catch (network: java.io.IOException) {
      throw network
    } catch (_: Exception) {
      throw ShareVerificationRequired(challenge.appId, "验证后读取帖子失败，请稍后再试")
    }
  }
}

internal fun parseShareId(response: JSONObject): String {
  val status = firstValue(response, "status")
  if (status.equals("show_captcha", true)) {
    val appId = resolveCaptchaAppId(
      response.opt("appid"), response.optJSONObject("result")?.opt("appid"), SHARE_PATH
    )
    throw ShareVerificationRequired(appId)
  }
  require(status.equals("ok", true) || status.equals("success", true)) { "分享链接解析失败" }
  val link = response.getJSONObject("result").getJSONObject("link")
  val id = firstValue(link, "linkid", "link_id")
  require(id.matches(Regex("[1-9][0-9]{0,18}"))) { "分享链接未返回有效帖子 ID" }
  return id
}

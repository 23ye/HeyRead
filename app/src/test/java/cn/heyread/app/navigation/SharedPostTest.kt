package cn.heyread.app.navigation

import cn.heyread.app.data.account.StoryDetailResolver
import cn.heyread.app.data.remote.DestinationTarget
import cn.heyread.app.data.remote.DestinationType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedPostTest {
  @Test fun extractsSupportedLinkFromProse() {
    val url = "https://api.xiaoheihe.cn/v3/bbs/app/api/web/share?h_camp=link&link_id=0a357303e259"
    assertEquals(url, firstSharedLink("标题 https://example.org/\n【$url】。heybox://user?user_id=123"))
    assertEquals("heybox://user?user_id=123", firstSharedLink("看这里：heybox://user?user_id=123。"))
    assertEquals(url, firstSharedLink("分享\n$url"))
  }

  @Test fun rejectsUnrelatedSharedText() {
    for (text in listOf(null, "", "普通文字", "file:///data/test", "https://www.xiaoheihe.cn.bad/app/bbs/link/123",
      "heybox://web?url=https%3A%2F%2Fexample.org", "heybox://link?link_id=1&link_id=2",
      "a".repeat(MAX_SHARED_TEXT) + "heybox://user?user_id=123")) assertNull(firstSharedLink(text))
  }

  @Test fun mobileShareUsesCanonicalLinkIdInsteadOfTrackingToken() {
    val url = "https://www.xiaoheihe.cn/bbs/post_share?link_id=3dca73063133&h_camp=link&new_post_share_style_v2=1&h_src=YXBwX3NoYXJl"
    assertEquals(HeyboxLink.Share("3dca73063133"), parseHeyboxLink(url))
    val payload = """{"protocol_type":"openLink","link":{"linkid":200310358,"link_tag":27},"open_source":"/bbs/post_share","h_track":{"link_id":"3dca73063133"}}"""
    fun encoded(json: String) = "heybox://" + java.net.URLEncoder.encode(json, "UTF-8")
    assertEquals(HeyboxLink.Post("200310358"), parseHeyboxLink(encoded(payload)))
    assertNull(parseHeyboxLink(encoded(payload.replace("openLink", "openRouterPath"))))
    assertNull(parseHeyboxLink(encoded(payload.replace("linkid", "missing"))))
    assertNull(parseHeyboxLink("heybox://%7Bbroken"))
  }

  @Test fun acceptsApiWebShareWhileIgnoringOtherApiPaths() {
    val path = "/v3/bbs/app/api/web/share?link_id=3dca73063133"
    assertEquals(HeyboxLink.Share("3dca73063133"), parseHeyboxLink("https://api.xiaoheihe.cn$path"))
    assertEquals(
      HeyboxLink.Post("200310358"),
      parseHeyboxLink("https://api.xiaoheihe.cn/v3/bbs/app/api/web/share?link_id=200310358"),
    )
    assertNull(parseHeyboxLink("https://api.xiaoheihe.cn/bbs/post_share?link_id=200310358"))
    assertNull(parseHeyboxLink("https://api.xiaoheihe.cn/bbs/app/link/tree?link_id=200310358"))
    assertEquals(HeyboxLink.Share("3dca73063133"), parseHeyboxLink("https://c.xiaoheihe.cn$path"))
    assertEquals(
      HeyboxLink.Share("3dca73063133"),
      parseHeyboxLink("https://www.xiaoheihe.cn/app/bbs/link/3dca73063133"),
    )
  }

  @Test fun acceptsPostShareAndVideo() {
    for (url in listOf(
      "https://api.xiaoheihe.cn/v3/bbs/app/api/web/share?link_id=123",
      "https://c.xiaoheihe.cn/bbs/post_share?link_id=123",
      "https://c.xiaoheihe.cn/v2/bbs/app/api/web/share?link_id=123",
      "heybox://c.xiaoheihe.cn/bbs/post_share?link_id=123",
      "heybox://link?link_id=123&link_tag=foo",
      "heybox://video/?link_id=123",
      "heybox://rollRoom?link_id=123",
      "heybox://web?url=https%3A%2F%2Fwww.xiaoheihe.cn%2Fapp%2Fbbs%2Flink%2F123",
      "heybox://web?url=https%3A%2F%2Fc.xiaoheihe.cn%2Fbbs%2Fpost_share%3Flink_id%3D123",
      "heybox://web?url=https%3A%2F%2Fapi.xiaoheihe.cn%2Fv3%2Fbbs%2Fapp%2Fapi%2Fweb%2Fshare%3Flink_id%3D123",
    )) assertEquals(url, HeyboxLink.Post("123"), parseHeyboxLink(url))
  }

  @Test fun recognizesGameAndCommunityDestinations() {
    assertEquals(HeyboxLink.Game(730), parseHeyboxLink("heybox://opengame?appid=730&game_type=steam"))
    for ((url, type) in listOf(
      "newsTopic?topic_id=42" to DestinationType.SECTION,
      "topic?topic_id=42" to DestinationType.SECTION,
      "user?user_id=42" to DestinationType.USER,
      "hashtag?hashtag_id=42" to DestinationType.HASHTAG,
    )) assertEquals(
      HeyboxLink.Destination(DestinationTarget(type, "42")),
      parseHeyboxLink("heybox://$url"),
    )
  }

  @Test fun decodesWebUrlOnceAndKeepsQuery() {
    val link = parseHeyboxLink("heybox://web?url=https%3A%2F%2Fexample.org%2F%3Fx%3Da%252Bb%26y%3D1")
    assertEquals("https://example.org/?x=a%2Bb&y=1", (link as HeyboxLink.Web).url.toString())
  }

  @Test fun acceptsHttpsShareWithUnencodedQueryCharacters() {
    val url =
      "https://www.xiaoheihe.cn/bbs/post_share?link_id=3dca73063133&h_track={\"a\":1}&extra=[x]|y z"
    assertEquals(HeyboxLink.Share("3dca73063133"), parseHeyboxLink(url))
    assertNull(parseHeyboxLink("https://www.xiaoheihe.cn:8443/bbs/post_share?link_id=3dca73063133"))
  }

  @Test fun rejectsUnrelatedLinksAndInvalidIds() {
    for (url in listOf(
      "https://c.xiaoheihe.cn.example.org/bbs/post_share?link_id=123",
      "alpha://video?link_id=123",
      "https://c.xiaoheihe.cn/mall/detail/?link_id=123",
      "https://c.xiaoheihe.cn/game/share_game_detail?appid=730",
      "https://c.xiaoheihe.cn/chatroom/share/123",
      "https://c.xiaoheihe.cn/wiki/home",
      "heybox://link?link_id=123&link_id=456",
      "heybox://link?link_id=%",
      "heybox://link",
      "heybox://web?url=javascript:alert(1)",
      "heybox://web?url=heybox://link?link_id=123",
      "heybox://web?url=https://user@example.org/",
      "heybox://opengame?appid=99999999999",
      "heybox://gameAlbum?id=123",
      "heybox://openorder?order_id=123",
    )) assertNull(url, parseHeyboxLink(url))
    for (id in listOf("", "0", "-1", "123/456", "123?origin=x", "1".repeat(20))) {
      assertNull(parseHeyboxLink("heybox://link?link_id=$id"))
    }
  }

  @Test fun fillsMissingTitleWithoutReplacingFeedTitle() {
    val story = externalStory("123")
    val detail = story.copy(title = "详情")
    assertEquals("详情", StoryDetailResolver.mergeCachedDetail(story, detail).title)
    assertEquals("列表", StoryDetailResolver.mergeCachedDetail(story.copy(title = "列表"), detail).title)
  }

  @Test fun numericShareNeverGuessesPostOnFailure() = runTest {
    val id = "318294756102"
    val share = parseHeyboxLink("HTTPS://www.xiaoheihe.cn/bbs/post_share?link_id=$id")
      as HeyboxLink.Share
    assertEquals(HeyboxLink.Post("123"), share.resolve { "123" })
    assertEquals(share, share.resolve { error("unavailable") })
    assertEquals(share, share.resolve {
      cn.heyread.app.data.remote.parseShareId(org.json.JSONObject().put("status", "error"))
    })
    for (host in listOf("www.xiaoheihe.cn", "xiaoheihe.cn")) {
      assertEquals(HeyboxLink.Post(id), parseHeyboxLink("https://$host/app/bbs/link/$id"))
    }
    assertEquals(HeyboxLink.Post(id), parseHeyboxLink("HEYBOX://link?link_id=$id"))
    val json = """{"protocol_type":"openLink","link":{"linkid":$id}}"""
    assertEquals(HeyboxLink.Post(id), parseHeyboxLink("HEYBOX://" + java.net.URLEncoder.encode(json, "UTF-8")))
    val token = HeyboxLink.Share("3dca73063133")
    assertEquals(token, token.resolve { error("unavailable") })
  }

  @Test(expected = kotlinx.coroutines.CancellationException::class)
  fun cancelledLookupNeverNavigatesToFallback() = runTest {
    HeyboxLink.Share("318294756102").resolve { throw kotlinx.coroutines.CancellationException() }
  }

  @Test fun verificationDoesNotFallBackToNumericPost() = runTest {
    val link = HeyboxLink.Share("318294756102").resolve {
      cn.heyread.app.data.remote.parseShareId(org.json.JSONObject().put("status", "show_captcha"))
    }
    assertEquals(HeyboxLink.ShareFailure::class.java, link.javaClass)
  }

  @Test fun networkFailureCanRetrySameShare() = runTest {
    val share = HeyboxLink.Share("3dca73063133")
    val failure = share.resolve { throw java.io.IOException() }
    assertEquals(HeyboxLink.ShareFailure::class.java, failure.javaClass)
    assertEquals(HeyboxLink.Post("200310358"), share.resolve { "200310358" })
  }

  @Test fun shareTextUsesFullArticleTitleAndUrl() {
    val story = externalStory("123")
    val full = story.copy(title = "文章标题", url = "https://example.org/share")
    val presented = StoryDetailResolver.mergeCachedDetail(story, full)
    assertEquals("文章标题\nhttps://example.org/share", presented.shareText())
    assertEquals(story.url, story.shareText())
  }
}

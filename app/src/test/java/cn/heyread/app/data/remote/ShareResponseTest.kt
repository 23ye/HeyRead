package cn.heyread.app.data.remote

import cn.heyread.app.data.model.ArticleBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ShareResponseTest {
  private fun response(status: String, fields: String) =
    JSONObject("""{"status":"$status","result":{"link":{$fields}}}""")

  @Test fun skipsJsonNullAndSentinelStrings() {
    for (empty in listOf("null", "\"null\"", "\"undefined\"", "\" \"")) {
      val json = response("success", """"linkid":$empty,"link_id":123""")
      assertEquals("123", parseShareId(json))
    }
    assertEquals("42", parseShareId(response("OK", """"linkid":"42","link_id":123""")))
  }

  @Test fun rejectsErrorStatusAndMalformedId() {
    assertThrows(IllegalArgumentException::class.java) {
      parseShareId(response("failed", """"linkid":123"""))
    }
    assertThrows(IllegalArgumentException::class.java) {
      parseShareId(response("ok", """"linkid":"123/456""""))
    }
  }

  @Test fun prefersExistingThenWebThenBodyTitle() {
    val body = JSONObject().put("title", "正文")
    val link = JSONObject().put("title", "树标题")
    val web = JSONObject().put("title", JSONObject.NULL)
    assertEquals("树标题", detailTitle("", web, JSONObject(), link))
    assertEquals("正文", detailTitle("", web, body, link))
    assertEquals("", detailTitle("", web, null))
    web.put("title", "网页")
    assertEquals("网页", detailTitle("", web, body, link))
    assertEquals("列表", detailTitle("列表", web, body, link))
  }

  @Test fun detailImageResolvesCoverFromMetadataAndFallsBackToContentBlocks() {
    val web = JSONObject().put("imgs", JSONArray().put("https://cdn.example/web-img.jpg"))
    val tree = JSONObject().put("cover", "https://cdn.example/tree-cover.jpg")
    val body = JSONObject().put("thumb", "https://cdn.example/body-thumb.jpg")

    assertEquals(
      "https://cdn.example/existing.jpg",
      detailImage("https://cdn.example/existing.jpg", emptyList(), web, tree, body),
    )
    assertEquals(
      "https://cdn.example/tree-cover.jpg",
      detailImage(null, emptyList(), web, tree, body),
    )
    assertEquals(
      "https://cdn.example/web-img.jpg",
      detailImage("", emptyList(), web, JSONObject().put("cover", JSONObject().put("bad", "type")), body),
    )
    assertEquals(
      "https://cdn.example/body-thumb.jpg",
      detailImage(null, emptyList(), JSONObject().put("imgs", JSONArray().put("http://insecure.example/a.jpg")), body),
    )
    val objectImgs =
      JSONObject().put("imgs", JSONArray().put(JSONObject().put("origin_url", "https://cdn.example/obj-img.jpg")))
    assertEquals(
      "https://cdn.example/obj-img.jpg",
      detailImage(null, emptyList(), objectImgs, body),
    )
    assertEquals(
      "https://cdn.example/video-poster.jpg",
      detailImage(null, emptyList(), JSONObject().put("video_thumb", "https://cdn.example/video-poster.jpg")),
    )
    assertEquals(
      "https://cdn.example/block-img.jpg",
      detailImage(
        null,
        listOf(
          ArticleBlock.Paragraph("正文"),
          ArticleBlock.Quote(listOf(ArticleBlock.Image(url = "https://cdn.example/block-img.jpg"))),
        ),
        JSONObject(),
      ),
    )
    assertEquals(
      "https://cdn.example/block-video.jpg",
      detailImage(
        null,
        listOf(ArticleBlock.Video(url = "https://cdn.example/v.mp4", thumbnailUrl = "https://cdn.example/block-video.jpg")),
        JSONObject(),
      ),
    )
    assertNull(detailImage(null, listOf(ArticleBlock.Paragraph("纯文本")), JSONObject()))
  }

  private val params = publicLinkParams("3dca73063133")

  @Test fun publicLinkQueryMatchesReference() {
    assertEquals("3dca73063133", params["link_id"])
    assertEquals("3.0", params["web_version"])
    assertEquals("heybox_website", params["x_app"])
    assertEquals("20", params["limit"])
    assertEquals(params + ("link_id" to "200310358"), publicLinkParams("200310358"))
    assertEquals("V2V1Z67", WebRequestSigner().sign(
      SHARE_PATH, 1700000000L, "ABCDEF0123456789ABCDEF0123456789"
    ))
  }

  @Test fun structuredTreeContentWinsOverSummary() {
    val blocks = org.json.JSONArray("""[{"type":"text","text":"正文内容"}]""")
    for (value in listOf(blocks, blocks.toString())) {
      val link = JSONObject().put("content", value).put("text", "摘要")
      val parsed = cn.heyread.app.data.account.SharedArticleContentParser.fallback(link, JSONObject())
      assertEquals("正文内容", (parsed.first() as cn.heyread.app.data.model.ArticleBlock.Paragraph).text)
    }
  }
  private val challenge = JSONObject("""{"status":"show_captcha","result":{"appid":"12345"}}""")

  @Test fun mobileShareUsesLinkTreeChallengeWhenAppIdIsMissing() {
    val error = assertThrows(ShareVerificationRequired::class.java) {
      parseShareId(JSONObject().put("status", "show_captcha"))
    }
    assertEquals("199251710", error.appId)
  }

  @Test fun verifiesOnceAndResumesOriginalShare() = runTest {
    val requests = mutableListOf<Map<String, String>>()
    val proof = CaptchaProof("test-ticket", "test-random")
    val id = resolveVerifiedShare(params, { appId ->
      assertEquals("12345", appId)
      CaptchaCallbackResult.Completed(proof)
    }) { query ->
      requests.add(query)
      if (requests.size == 1) challenge else response("ok", """"linkid":200310358""")
    }
    assertEquals("200310358", id)
    assertEquals(listOf(params, params + mapOf(
      "captcha_type" to "confirm", "ticket" to "test-ticket", "randstr" to "test-random"
    )), requests)
    assertEquals(false, proof.consumeOnce())
  }

  @Test fun directSuccessSkipsPrompt() = runTest {
    val id = resolveVerifiedShare(params, { error("unexpected prompt") }) {
      response("ok", """"linkid":200310358""")
    }
    assertEquals("200310358", id)
  }

  @Test fun cancelledOrFailedVerificationDoesNotResubmit() = runTest {
    for (result in listOf(CaptchaCallbackResult.Cancelled, CaptchaCallbackResult.Failed("失败"))) {
      var count = 0
      val failure = runCatching {
        resolveVerifiedShare(params, { result }) { count++; challenge }
      }.exceptionOrNull()
      assertEquals(ShareVerificationRequired::class.java, failure?.javaClass)
      assertEquals(1, count)
    }
  }

  @Test fun repeatedChallengeDoesNotLoop() = runTest {
    var count = 0
    val failure = runCatching {
      resolveVerifiedShare(params, {
        CaptchaCallbackResult.Completed(CaptchaProof("test-ticket", "test-random"))
      }) { count++; challenge }
    }.exceptionOrNull()
    assertEquals(ShareVerificationRequired::class.java, failure?.javaClass)
    assertEquals(2, count)
  }

  @Test(expected = CancellationException::class)
  fun supersededShareCancelsConfirmation() = runTest {
    resolveVerifiedShare(params, {
      CaptchaCallbackResult.Completed(CaptchaProof("test-ticket", "test-random"))
    }) { query ->
      if ("ticket" in query) throw CancellationException()
      challenge
    }
  }
}

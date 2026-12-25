package com.zxhhyj.starmusic.cloud

import com.zxhhyj.music.protocol.StarMusicApiPaths
import com.zxhhyj.music.protocol.auth.StarMusicAuthResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 云曲库媒体接口：路径与游标编码、取流地址校验、账号切换。 / Media endpoints of the SDK. */
class StarMusicCloudSdkTest {

    private val root = "https://example.test"

    private class FakeTransport(private val respond: suspend (Request) -> CloudHttpResponse) : CloudTransport {
        val requests = mutableListOf<Request>()

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
        ): CloudHttpResponse {
            val request = Request(method, url, headers, body)
            requests += request
            return respond(request)
        }
    }

    private data class Request(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val body: String?,
    )

    private class MemoryStore : CloudStorage {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    /** 登录一次再交给用例，避免每个用例自己拼会话。 / Signs in once so each case starts from a real session. */
    private suspend fun signedInSdk(transport: FakeTransport, server: String = root): StarMusicCloudSdk {
        val sdk = StarMusicCloudSdk(transport, MemoryStore(), { server })
        assertTrue(sdk.login("alice@example.test", "a test password"))
        return sdk
    }

    private fun loggedIn(respond: suspend (Request) -> CloudHttpResponse): FakeTransport =
        FakeTransport { request ->
            if (request.url == "$root${StarMusicApiPaths.AUTH_LOGIN}") {
                CloudHttpResponse(200, json.encodeToString(StarMusicAuthResponse("user-1", "access-1", "refresh-1", 1_800_000_000_000)))
            } else {
                respond(request)
            }
        }

    @Test
    fun encodesCursorAndSendsBearerToken() = runTest {
        val transport = loggedIn { request ->
            when (request.url) {
                "$root${StarMusicApiPaths.TRACKS}" -> CloudHttpResponse(200, """{"tracks":[]}""")
                "$root${StarMusicApiPaths.TRACKS}?cursor=next%2B%2F%E6%B1%89" ->
                    CloudHttpResponse(200, """{"tracks":[{"id":"track-2","sizeBytes":1,"mime":"audio/mpeg","createdAt":1}]}""")

                else -> error("Unexpected ${request.url}")
            }
        }
        val sdk = signedInSdk(transport)

        assertEquals(0, sdk.tracks().tracks.size)
        val page = sdk.tracks("next+/汉")
        assertEquals("track-2", page.tracks.single().id)

        val tracksRequest = transport.requests.last()
        assertEquals("GET", tracksRequest.method)
        assertEquals("Bearer access-1", tracksRequest.headers["Authorization"])
    }

    @Test
    fun validatesStreamUrlsAndRejectsForgedTickets() = runTest {
        val invalid = listOf(
            "https://cos.test/u/song.mp3?signature=external",
            "https://example.test.evil.test/api/v1/stream?ticket=valid",
            "https://example.test@other.test/api/v1/stream?ticket=valid",
            "https://example.test:444/api/v1/stream?ticket=valid",
            "http://example.test/api/v1/stream?ticket=valid",
            "https://example.test/song.mp3?ticket=valid",
            "https://example.test/api/v1/stream?ticket=",
            "https://example.test/api/v1/stream?ticket=one&ticket=two",
            "https://example.test/api/v1/stream?ticket=valid#fragment",
        )
        for (url in invalid) {
            val sdk = signedInSdk(
                loggedIn { CloudHttpResponse(200, """{"url":"$url"}""") },
            )
            assertFailsWith<IllegalArgumentException>(url) { sdk.play("track-1") }
        }
    }

    @Test
    fun acceptsStreamUrlsFromAnotherTrustedNode() = runTest {
        val url = "https://media-new-node.example.test/api/v1/stream?ticket=payload.signature"
        val sdk = signedInSdk(loggedIn { CloudHttpResponse(200, """{"url":"$url"}""") })

        assertEquals(url, sdk.play("track-1").url)
    }

    @Test
    fun rejectsPlaybackWhenTheServerChangesMidRequest() = runTest {
        var server = root
        val transport = loggedIn { request ->
            when (request.url) {
                "$root${StarMusicApiPaths.play("track-1", direct = true)}" -> {
                    // 请求期间服务器地址被改掉：这条响应属于旧会话，必须作废。
                    // The server changes mid-request: the response belongs to a stale session.
                    server = "https://other.example.test"
                    CloudHttpResponse(200, """{"url":"$root/api/v1/stream?ticket=old"}""")
                }

                else -> error("Unexpected ${request.url}")
            }
        }
        val sdk = StarMusicCloudSdk(transport, MemoryStore(), { server })
        assertTrue(sdk.login("alice@example.test", "a test password"))

        assertFailsWith<CloudHttpException> { sdk.play("track-1") }
    }

    @Test
    fun downloadUsesDownloadEndpointAndValidatesUrl() = runTest {
        val transport = loggedIn { request ->
            assertEquals("$root${StarMusicApiPaths.download("track-1", direct = true)}", request.url)
            CloudHttpResponse(200, """{"url":"$root/api/v1/stream?ticket=download"}""")
        }
        val sdk = signedInSdk(transport)

        assertEquals("$root/api/v1/stream?ticket=download", sdk.download("track-1").url)
        assertEquals("GET", transport.requests.last().method)
    }

    @Test
    fun usageReadsDailyCountersWithRange() = runTest {
        val transport = loggedIn { request ->
            assertEquals("$root${StarMusicApiPaths.USAGE}?from=2026-12-01&to=2026-12-31", request.url)
            CloudHttpResponse(200, """{"days":[{"day":"2026-12-01","bytesOut":1048576,"bytesIn":0}]}""")
        }
        val sdk = signedInSdk(transport)

        val usage = sdk.usage("2026-12-01", "2026-12-31")
        assertEquals(1_048_576L, usage.days.single().bytesOut)
        assertEquals("GET", transport.requests.last().method)
    }

    @Test
    fun deleteTrackIsIdempotentOn404AndSurfacesRealFailures() = runTest {
        val transport = loggedIn { request ->
            assertEquals("DELETE", request.method)
            assertEquals("$root${StarMusicApiPaths.track("track-1")}", request.url)
            CloudHttpResponse(204, "")
        }
        signedInSdk(transport).deleteTrack("track-1")

        // 已经删掉再点一次：404 不报错。
        signedInSdk(loggedIn { CloudHttpResponse(404, """{"error":"track not found"}""") })
            .deleteTrack("track-1")

        for (status in listOf(409, 500)) {
            val failing = signedInSdk(loggedIn { CloudHttpResponse(status, "") })
            assertFailsWith<CloudHttpException> { failing.deleteTrack("track-1") }
        }
    }

    @Test
    fun deleteIsRejectedWhenTheServerChanges() = runTest {
        var server = root
        val transport = FakeTransport { request ->
            when (request.url) {
                "$root${StarMusicApiPaths.AUTH_LOGIN}" ->
                    CloudHttpResponse(200, json.encodeToString(StarMusicAuthResponse("user-1", "access-1", "refresh-1", 1_800_000_000_000)))

                "$root${StarMusicApiPaths.track("track-1")}" -> {
                    server = "https://other.example.test"
                    CloudHttpResponse(204, "")
                }

                else -> error("Unexpected ${request.url}")
            }
        }
        val sdk = StarMusicCloudSdk(transport, MemoryStore(), { server })
        assertTrue(sdk.login("alice@example.test", "a test password"))

        assertFailsWith<CloudHttpException> { sdk.deleteTrack("track-1") }
    }

    @Test
    fun decodesQuotaAndRejectsHttpFailures() = runTest {
        val sdk = signedInSdk(
            loggedIn { request ->
                when (request.url) {
                    "$root${StarMusicApiPaths.QUOTA}" ->
                        CloudHttpResponse(200, """{"quotaBytes":100,"usedBytes":42,"pendingBytes":0,"remainingBytes":58}""")

                    else -> CloudHttpResponse(500, "")
                }
            },
        )

        assertEquals(58L, sdk.quota().remainingBytes)

        val failing = signedInSdk(loggedIn { CloudHttpResponse(500, "") })
        assertEquals(500, assertFailsWith<CloudHttpException> { failing.quota() }.status)
    }

    @Test
    fun searchesTracksAndReadsLyrics() = runTest {
        val sdk = signedInSdk(
            loggedIn { request ->
                when (request.url) {
                    "$root${StarMusicApiPaths.search("夜曲")}" -> CloudHttpResponse(
                        200,
                        """{"tracks":[{"id":"track-9","title":"夜曲","sizeBytes":10,"mime":"audio/mpeg","createdAt":1}]}""",
                    )

                    "$root${StarMusicApiPaths.lyrics("track-9")}" ->
                        CloudHttpResponse(200, """{"trackId":"track-9","text":"[00:00.00]hello","format":"lrc"}""")

                    else -> error("Unexpected ${request.url}")
                }
            },
        )

        val hit = sdk.search("夜曲").tracks.single()
        assertEquals("track-9", hit.id)
        assertEquals("[00:00.00]hello", sdk.lyrics("track-9"))
    }

    @Test
    fun blankSearchDoesNotHitTheServer() = runTest {
        val transport = loggedIn { error("Unexpected ${it.url}") }
        val sdk = signedInSdk(transport)

        assertTrue(sdk.search("   ").tracks.isEmpty())
        val before = transport.requests.size
        assertTrue(sdk.search("").tracks.isEmpty())
        assertEquals(before, transport.requests.size)
    }

    @Test
    fun plansSubscriptionAndHuaweiIapOrderLifecycle() = runTest {
        val sdk = signedInSdk(
            loggedIn { request ->
                when (request.url) {
                    "$root${StarMusicApiPaths.PLANS}" -> CloudHttpResponse(
                        200,
                        """{"plans":[{"code":"go","name":"Go","priceCents":500,"quotaBytes":5368709120,"trafficBytes":21474836480,"maxDevices":3,"allowStream":true,"maxBitrate":320000,"allowDownload":true,"durationDays":30,"huaweiProductId":"go_30d","huaweiProductType":"non_renewable"}]}""",
                    )
                    "$root${StarMusicApiPaths.SUBSCRIPTION}" -> CloudHttpResponse(
                        200,
                        """{"subscription":{"plan":"go","startedAt":100,"expiresAt":200,"source":"huawei_iap"}}""",
                    )
                    "$root${StarMusicApiPaths.ORDERS}" -> if (request.method == "POST") {
                        CloudHttpResponse(
                            201,
                            """{"order":{"id":"ord_1","plan":"go","amountCents":500,"currency":"CNY","channel":"huawei_iap","status":"created","durationDays":30,"createdAt":100},"huaweiIap":{"productId":"go_30d","productType":"non_renewable","developerPayload":"ord_1"}}""",
                        )
                    } else {
                        CloudHttpResponse(200, """{"orders":[]}""")
                    }
                    "$root${StarMusicApiPaths.orderVerifyHuaweiIap("ord_1")}" -> CloudHttpResponse(
                        200,
                        """{"order":{"id":"ord_1","plan":"go","amountCents":500,"currency":"CNY","channel":"huawei_iap","channelTxn":"hw_1","status":"paid","durationDays":30,"createdAt":100,"paidAt":110},"subscription":{"plan":"go","startedAt":110,"expiresAt":2592110,"source":"huawei_iap"},"purchaseToken":"tok_1","purchaseOrderId":"hw_1","productType":"non_renewable","acknowledged":true}""",
                    )
                    else -> error("Unexpected ${request.url}")
                }
            },
        )

        val plans = sdk.plans().plans
        assertEquals("go_30d", plans.single().huaweiProductId)
        assertEquals("go", sdk.subscription().subscription?.plan)

        val created = sdk.createOrder("go", "huawei_iap")
        assertEquals("ord_1", created.order.id)
        assertEquals("ord_1", created.huaweiIap?.developerPayload)

        val verified = sdk.verifyHuaweiIap("ord_1", """{"jwsPurchaseOrder":"jws"}""")
        assertEquals("paid", verified.order.status)
        assertEquals("tok_1", verified.purchaseToken)
        assertTrue(verified.acknowledged)
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

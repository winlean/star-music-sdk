package com.zxhhyj.music.protocol

import com.zxhhyj.music.protocol.music.TrackDto
import com.zxhhyj.music.protocol.music.UploadGrantRequest
import com.zxhhyj.music.protocol.music.UploadGrantResponse
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 协议层最少的契约测试：线上形状不能被随手改坏。
 * The protocol layer's minimum contract tests: the wire shape must not silently drift.
 */
class ProtocolSerializationTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun starMusicV1UsesCamelCaseAndEncodesPathSegments() {
        val wire = """{"userId":"user-1","accessToken":"access","refreshToken":"refresh","expiresAt":42}"""
        val tokens = json.decodeFromString<com.zxhhyj.music.protocol.auth.StarMusicAuthResponse>(wire)
        assertEquals("user-1", tokens.userId)
        assertEquals("access", tokens.accessToken)
        assertEquals("refresh", tokens.refreshToken)
        assertEquals(42L, tokens.expiresAt)
        assertEquals("/api/v1/auth/login", StarMusicApiPaths.AUTH_LOGIN)
        assertEquals("/api/v1/tracks/a%2Fb%20%E6%B1%89/play", StarMusicApiPaths.play("a/b 汉"))
        assertEquals("/api/v1/uploads", StarMusicApiPaths.UPLOADS)
        assertEquals("/api/v1/stream", StarMusicApiPaths.STREAM)
        assertEquals("/api/v1/tracks/a%2Fb%20%E6%B1%89/play?delivery=direct", StarMusicApiPaths.play("a/b 汉", direct = true))
        assertEquals("/api/v1/media/upload-grants", StarMusicApiPaths.MEDIA_UPLOAD_GRANTS)
        assertEquals("/api/v1/media/upload", StarMusicApiPaths.MEDIA_UPLOAD)
    }

    @Test
    fun uploadGrantUsesCamelCaseAndReturnsOnlyControlledTarget() {
        val request = UploadGrantRequest(42L)
        assertEquals("""{"sizeBytes":42}""", json.encodeToString(request))
        val response = UploadGrantResponse("https://media-a.example.test/api/v1/media/upload", "ticket", 42L)
        assertEquals("""{"url":"https://media-a.example.test/api/v1/media/upload","ticket":"ticket","expiresAt":42}""", json.encodeToString(response))
        assertEquals(response, json.decodeFromString<UploadGrantResponse>(json.encodeToString(response)))
    }

    @Test
    fun mediaEndpointsOnlyTrustCanonicalRootAndConfiguredHostNamespace() {
        val root = "https://music.example.test"
        val trusted = listOf(root, "https://media-a.music.example.test", "https://media-new-node.music.example.test")
        for (origin in trusted) {
            assertTrue(StarMusicMediaUrls.isUploadUrl(root, origin + StarMusicApiPaths.MEDIA_UPLOAD))
            assertTrue(StarMusicMediaUrls.isStreamUrl(root, origin + StarMusicApiPaths.STREAM + "?ticket=abc.def"))
        }
        val untrusted = listOf(
            "http://media-a.music.example.test",
            "https://media-a.example.test",
            "https://media-a.music.example.test:443",
            "https://media-a.music.example.test:444",
            "https://media-a.music.example.test.",
            "https://media-.music.example.test",
            "https://media-a-.music.example.test",
            "https://media-a.b.music.example.test",
            "https://media-a.music.example.test@other.test",
            "https://media-a.music.example.test.evil.test",
            "https://MEDIA-A.music.example.test",
            "https://other.music.example.test",
            "//media-a.music.example.test",
        )
        for (origin in untrusted) {
            assertFalse(StarMusicMediaUrls.isUploadUrl(root, origin + StarMusicApiPaths.MEDIA_UPLOAD), origin)
            assertFalse(StarMusicMediaUrls.isStreamUrl(root, origin + StarMusicApiPaths.STREAM + "?ticket=abc.def"), origin)
        }
        val media = trusted.last()
        for (suffix in listOf("?", "?ticket=x", "#fragment", "/", "/../upload")) {
            assertFalse(StarMusicMediaUrls.isUploadUrl(root, media + StarMusicApiPaths.MEDIA_UPLOAD + suffix))
        }
        for (suffix in listOf("", "abc&ticket=def", "abc#fragment", "abc%2Edef", "abc/def")) {
            assertFalse(StarMusicMediaUrls.isStreamUrl(root, media + StarMusicApiPaths.STREAM + "?ticket=$suffix"))
        }
        val local = "http://127.0.0.1:8081"
        assertTrue(StarMusicMediaUrls.isUploadUrl(local, local + StarMusicApiPaths.MEDIA_UPLOAD))
        assertTrue(StarMusicMediaUrls.isStreamUrl(local, local + StarMusicApiPaths.STREAM + "?ticket=abc.def"))
        assertFalse(StarMusicMediaUrls.isUploadUrl("http://example.test", "http://example.test/api/v1/media/upload"))
        assertFalse(StarMusicMediaUrls.isUploadUrl(local, "https://media-a.127.0.0.1/api/v1/media/upload"))
        assertTrue(StarMusicMediaUrls.isUploadTicket("A".repeat(43)))
        assertFalse(StarMusicMediaUrls.isUploadTicket("A".repeat(42)))
        assertFalse(StarMusicMediaUrls.isUploadTicket("A".repeat(42) + "="))
    }

    @Test
    fun uploadReturnsCreatedTrackDto() {
        val wire = """{"id":"track-1","sizeBytes":42,"mime":"audio/mpeg","createdAt":3}"""
        val track = json.decodeFromString<TrackDto>(wire)
        assertEquals(TrackDto("track-1", sizeBytes = 42, mime = "audio/mpeg", createdAt = 3), track)
        assertEquals(track, json.decodeFromString<TrackDto>(json.encodeToString(track)))
    }

    @Test
    fun playlistPathEncodesId() {
        assertEquals("/api/v1/playlists", StarMusicApiPaths.PLAYLISTS)
        assertEquals("/api/v1/playlists/a%2Fb", StarMusicApiPaths.playlist("a/b"))
        assertEquals("/api/v1/playlists/p1/tracks", StarMusicApiPaths.playlistTracks("p1"))
        assertEquals("/api/v1/playlists/p1/tracks/t%3F1", StarMusicApiPaths.playlistTrack("p1", "t?1"))
    }

    @Test
    fun searchPathEncodesQuery() {
        assertEquals("/api/v1/search?q=%E6%99%B4%E5%A4%A9", StarMusicApiPaths.search("晴天"))
        assertEquals("/api/v1/search?q=a%20b&limit=10", StarMusicApiPaths.search("a b", 10))
    }

    @Test
    fun lyricsAndPlaysPaths() {
        assertEquals("/api/v1/tracks/t1/lyrics", StarMusicApiPaths.lyrics("t1"))
        assertEquals("/api/v1/plays", StarMusicApiPaths.PLAYS)
    }

    @Test
    fun membershipAndOrderPathsAndDtosRoundTrip() {
        assertEquals("/api/v1/plans", StarMusicApiPaths.PLANS)
        assertEquals("/api/v1/subscription", StarMusicApiPaths.SUBSCRIPTION)
        assertEquals("/api/v1/subscription/restore/huawei-iap", StarMusicApiPaths.SUBSCRIPTION_RESTORE_HUAWEI_IAP)
        assertEquals("/api/v1/orders", StarMusicApiPaths.ORDERS)
        assertEquals("/api/v1/orders/ord%2F1", StarMusicApiPaths.order("ord/1"))
        assertEquals("/api/v1/orders/ord_1/verify/huawei-iap", StarMusicApiPaths.orderVerifyHuaweiIap("ord_1"))

        val create = com.zxhhyj.music.protocol.music.CreateOrderRequest(
            plan = "go",
            channel = com.zxhhyj.music.protocol.music.PaymentChannels.HUAWEI_IAP,
        )
        assertEquals(
            """{"plan":"go","channel":"huawei_iap"}""",
            json.encodeToString(create),
        )
        val plan = com.zxhhyj.music.protocol.music.PlanDto(
            code = "go",
            name = "Go",
            priceCents = 500,
            quotaBytes = 5368709120L,
            trafficBytes = 21474836480L,
            maxDevices = 3,
            allowStream = true,
            maxBitrate = 320000,
            allowDownload = true,
            durationDays = 30,
            huaweiProductId = "star_music_go_30d",
            huaweiProductType = com.zxhhyj.music.protocol.music.HuaweiIapProductTypes.NON_RENEWABLE,
        )
        assertEquals(plan, json.decodeFromString(json.encodeToString(plan)))
    }
}

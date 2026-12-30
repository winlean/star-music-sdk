package com.zxhhyj.starmusic.cloud

import com.zxhhyj.music.protocol.StarMusicApiPaths
import com.zxhhyj.music.protocol.auth.StarMusicAuthResponse
import com.zxhhyj.music.protocol.auth.StarMusicCodeRequest
import com.zxhhyj.music.protocol.auth.StarMusicLoginRequest
import com.zxhhyj.music.protocol.auth.StarMusicLogoutRequest
import com.zxhhyj.music.protocol.auth.StarMusicRefreshRequest
import com.zxhhyj.music.protocol.auth.StarMusicRegisterRequest
import com.zxhhyj.music.protocol.music.UploadGrantRequest
import com.zxhhyj.music.protocol.music.UploadGrantResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Star Music 云会话引擎：登录、注册、恢复、刷新、账号切换与两步上传。 / Session engine of the cloud SDK. */
class StarMusicCloudAuthTest {
    @Test
    fun loginRestoresAndLogoutClearsSessionWithoutLosingDeviceId() = runTest {
        val store = MemoryStore()
        var device: String? = null
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> {
                    assertEquals("POST", request.method)
                    val login = json.decodeFromString<StarMusicLoginRequest>(request.body!!)
                    assertEquals("alice@example.test", login.email)
                    assertEquals(PASSWORD, login.password)
                    assertTrue(login.deviceId.isNotBlank())
                    device?.let { assertEquals(it, login.deviceId) }
                    device = login.deviceId
                    response()
                }
                StarMusicApiPaths.QUOTA -> {
                    assertEquals("Bearer access-1", request.headers["Authorization"])
                    CloudHttpResponse(200, """{"quotaBytes":100,"usedBytes":0,"pendingBytes":0,"remainingBytes":100}""")
                }
                StarMusicApiPaths.AUTH_LOGOUT -> {
                    assertEquals(StarMusicLogoutRequest("refresh-1"), json.decodeFromString<StarMusicLogoutRequest>(request.body!!))
                    CloudHttpResponse(204, "")
                }
                else -> error("Unexpected request")
            }
        }
        val first = StarMusicCloudSdk(transport, store, { "HTTPS://EXAMPLE.TEST:443/" })
        assertTrue(first.login(" Alice@Example.Test ", PASSWORD))
        assertEquals(Stage.LOGGED_IN, first.stage())
        assertEquals("user-1", first.user?.id)
        assertEquals(ROOT, first.session?.serverUrl)
        assertFalse(store.values.values.any { PASSWORD in it })

        val restored = StarMusicCloudSdk(transport, store, { ROOT })
        restored.preload()
        assertNull(restored.user)
        assertTrue(restored.restoreSession())
        assertTrue(restored.restoreSession())
        assertEquals(1, transport.requests.count { it.url.endsWith(StarMusicApiPaths.QUOTA) })
        assertEquals("alice@example.test", restored.user?.email)
        val generation = restored.generation
        restored.logout()
        assertNull(restored.user)
        assertNotEquals(generation, restored.generation)
        val afterLogout = StarMusicCloudSdk(transport, store, { ROOT })
        assertFalse(afterLogout.restoreSession())
        assertTrue(afterLogout.login("alice@example.test", PASSWORD))
    }

    @Test
    fun unavailableDeviceIdIsNotReplacedByFailedLoginAndRecovers() = runTest {
        val store = MemoryStore()
        store.values["device_id"] = "original-device"
        store.unavailableKeys += "device_id"
        var deviceSeen: String? = null
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> {
                    deviceSeen = json.decodeFromString<StarMusicLoginRequest>(request.body!!).deviceId
                    response()
                }
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })

        assertFalse(client.login("alice@example.test", PASSWORD))
        assertEquals("original-device", store.values["device_id"])
        assertTrue(transport.requests.isEmpty(), "设备 ID 暂时不可读时不能带着新 ID 登录")

        store.unavailableKeys.clear()
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertEquals("original-device", deviceSeen)
        assertEquals("original-device", store.values["device_id"])
    }

    @Test
    fun unavailableSessionIsNotOverwrittenByLoginOrClearedByLogout() = runTest {
        val store = MemoryStore()
        val sessionJson = """{"server":"$ROOT","email":"alice@example.test","tokens":{"userId":"user-1","accessToken":"access-1","refreshToken":"refresh-1","expiresAt":1800000000000}}"""
        store.values["session"] = sessionJson
        store.unavailableKeys += "session"
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.QUOTA -> CloudHttpResponse(
                    200,
                    """{"quotaBytes":100,"usedBytes":0,"pendingBytes":0,"remainingBytes":100}""",
                )
                StarMusicApiPaths.AUTH_LOGOUT -> CloudHttpResponse(204, "")
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        client.preload()

        assertFalse(client.restoreSession())
        assertFalse(client.login("alice@example.test", PASSWORD))
        assertEquals(sessionJson, store.values["session"])
        client.logout()
        assertEquals(sessionJson, store.values["session"])

        store.unavailableKeys.clear()
        assertTrue(client.restoreSession())
        assertEquals("alice@example.test", client.user?.email)
        assertEquals(sessionJson, store.values["session"])
    }

    @Test
    fun unavailableCredentialsBlockLoginAndRegistrationBeforeAnyNetworkRequest() = runTest {
        var registrationRequests = 0
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_CODE -> CloudHttpResponse(204, "")
                StarMusicApiPaths.AUTH_REGISTER -> {
                    registrationRequests++
                    response()
                }
                else -> error("Unexpected request: ${request.url}")
            }
        }

        val deviceStore = MemoryStore()
        deviceStore.values["device_id"] = "original-device"
        deviceStore.unavailableKeys += "device_id"
        val deviceClient = StarMusicCloudSdk(transport, deviceStore, { ROOT })
        assertFalse(deviceClient.login("alice@example.test", PASSWORD))
        assertEquals(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE, deviceClient.lastError?.code)
        assertEquals("original-device", deviceStore.values["device_id"])

        val sessionStore = MemoryStore()
        sessionStore.values["session"] = "existing-undecryptable-session"
        sessionStore.unavailableKeys += "session"
        val sessionClient = StarMusicCloudSdk(transport, sessionStore, { ROOT })
        assertFalse(sessionClient.login("alice@example.test", PASSWORD))
        assertEquals(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE, sessionClient.lastError?.code)
        assertEquals("existing-undecryptable-session", sessionStore.values["session"])

        val registrationStore = MemoryStore()
        val registrationClient = StarMusicCloudSdk(transport, registrationStore, { ROOT })
        assertTrue(registrationClient.requestRegistrationCode("alice@example.test"))
        registrationStore.values["session"] = "existing-undecryptable-session"
        registrationStore.unavailableKeys += "session"
        assertFalse(registrationClient.completeRegistration("123456", PASSWORD))
        assertEquals(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE, registrationClient.lastError?.code)
        assertEquals(0, registrationRequests, "会话凭据不可用时不能在服务端创建账号")
        assertEquals("existing-undecryptable-session", registrationStore.values["session"])
        assertTrue(transport.requests.none { it.url.endsWith(StarMusicApiPaths.AUTH_LOGIN) })
    }

    @Test
    fun deviceIdPersistenceFailureStopsLoginBeforeNetwork() = runTest {
        val store = MemoryStore()
        store.failVerifiedFlush = true
        val transport = FakeTransport { error("Unexpected request: ${it.url}") }
        val client = StarMusicCloudSdk(transport, store, { ROOT })

        assertFalse(client.login("alice@example.test", PASSWORD))

        assertEquals(CloudAuthErrorCode.STORAGE_FAILED, client.lastError?.code)
        assertTrue(transport.requests.isEmpty())
        assertTrue(store.values.isEmpty())
        assertFalse(client.isLoggedIn)
    }

    @Test
    fun registrationFailuresDistinguishVerificationCodeLocalStorageAndServerErrors() = runTest {
        val verifyStore = MemoryStore()
        val verifyTransport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_CODE -> CloudHttpResponse(204, "")
                StarMusicApiPaths.AUTH_REGISTER -> CloudHttpResponse(400, """{"error":"invalid_code"}""")
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val verifyClient = StarMusicCloudSdk(verifyTransport, verifyStore, { ROOT })
        assertTrue(verifyClient.requestRegistrationCode("alice@example.test"))
        assertFalse(verifyClient.completeRegistration("000000", PASSWORD))
        assertEquals(CloudAuthErrorCode.VERIFICATION_FAILED, verifyClient.lastError?.code)
        assertEquals(400, verifyClient.lastError?.httpStatus)
        assertFalse(verifyClient.isLoggedIn)

        val serverStore = MemoryStore()
        val serverTransport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_CODE -> CloudHttpResponse(204, "")
                StarMusicApiPaths.AUTH_REGISTER -> CloudHttpResponse(409, """{"error":"email_exists"}""")
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val serverClient = StarMusicCloudSdk(serverTransport, serverStore, { ROOT })
        assertTrue(serverClient.requestRegistrationCode("alice@example.test"))
        assertFalse(serverClient.completeRegistration("123456", PASSWORD))
        assertEquals(CloudAuthErrorCode.REGISTER_FAILED, serverClient.lastError?.code)
        assertEquals(409, serverClient.lastError?.httpStatus)

        val storageStore = MemoryStore()
        val storageTransport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_CODE -> CloudHttpResponse(204, "")
                StarMusicApiPaths.AUTH_REGISTER -> response()
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val storageClient = StarMusicCloudSdk(storageTransport, storageStore, { ROOT })
        assertTrue(storageClient.requestRegistrationCode("alice@example.test"))
        storageStore.failVerifiedFlush = true
        assertFalse(storageClient.completeRegistration("123456", PASSWORD))
        assertEquals(CloudAuthErrorCode.STORAGE_FAILED, storageClient.lastError?.code)
        assertFalse(storageClient.isLoggedIn)
        assertTrue(storageStore.values.keys.none { it == "session" })
    }

    @Test
    fun unavailableSessionStopsTokenRefreshBeforeRotation() = runTest {
        val store = MemoryStore()
        var refreshRequests = 0
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.AUTH_REFRESH -> {
                    refreshRequests++
                    response(access = "access-2", refresh = "refresh-2")
                }
                StarMusicApiPaths.TRACKS -> CloudHttpResponse(401, "")
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        store.unavailableKeys += "session"

        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)

        assertEquals(0, refreshRequests, "会话密文不可用时不能向服务端换取新令牌")
        assertEquals(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE, client.lastError?.code)
        assertTrue(client.isLoggedIn)
        assertTrue(store.values.containsKey("session"))
    }

    @Test
    fun registrationSendsCodeThenVerifiesWithoutPersistingPassword() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_CODE -> {
                    assertEquals(StarMusicCodeRequest("alice@example.test"), json.decodeFromString<StarMusicCodeRequest>(request.body!!))
                    assertFalse(PASSWORD in request.body.orEmpty())
                    CloudHttpResponse(204, "")
                }
                StarMusicApiPaths.AUTH_REGISTER -> {
                    val register = json.decodeFromString<StarMusicRegisterRequest>(request.body!!)
                    assertEquals("alice@example.test", register.email)
                    assertEquals("123456", register.code)
                    assertEquals(PASSWORD, register.password)
                    assertTrue(register.deviceId.isNotBlank())
                    response()
                }
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.requestRegistrationCode("alice@example.test"))
        assertEquals(Stage.CODE, client.stage())
        assertNull(client.user)
        assertFalse(store.values.values.any { PASSWORD in it })
        assertTrue(client.completeRegistration("123456", PASSWORD))
        assertEquals(Stage.LOGGED_IN, client.stage())
        assertFalse(store.values.values.any { PASSWORD in it })
    }

    @Test
    fun refreshesAnExpiredAccessTokenOnlyOnceForConcurrentRequests() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.AUTH_REFRESH -> {
                    assertEquals(StarMusicRefreshRequest("refresh-1"), json.decodeFromString<StarMusicRefreshRequest>(request.body!!))
                    yield()
                    response(access = "access-2", refresh = "refresh-2")
                }
                StarMusicApiPaths.TRACKS -> {
                    val token = request.headers["Authorization"]
                    if (token == "Bearer access-1") CloudHttpResponse(401, "")
                    else {
                        assertEquals("Bearer access-2", token)
                        CloudHttpResponse(200, "{}")
                    }
                }
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        val first = async { client.request("GET", StarMusicApiPaths.TRACKS) }
        val second = async { client.request("GET", StarMusicApiPaths.TRACKS) }
        assertEquals(200, first.await().status)
        assertEquals(200, second.await().status)
        assertEquals(1, transport.requests.count { it.url.endsWith(StarMusicApiPaths.AUTH_REFRESH) })
        assertEquals(generation, client.generation)
        assertTrue(store.values.values.any { "refresh-2" in it })
    }

    @Test
    fun loginFailureIsReportedWhenSessionCannotBePersisted() = runTest {
        val store = MemoryStore()
        store.values["device_id"] = "device-fixed"
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        store.failVerifiedFlush = true

        assertFalse(client.login("alice@example.test", PASSWORD))
        assertEquals(CloudAuthErrorCode.STORAGE_FAILED, client.lastError?.code)
        assertFalse(client.isLoggedIn)
        assertTrue(store.values.keys.none { it == "session" }, "失败写入不能留下内存与持久化分叉")
        assertEquals("device-fixed", store.values["device_id"])

        store.failVerifiedFlush = false
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertTrue(client.isLoggedIn)
    }

    @Test
    fun refreshTokenRotationFailureKeepsOldPersistedSessionAndRetries() = runTest {
        val store = MemoryStore()
        var access = "access-1"
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.AUTH_REFRESH -> {
                    access = "access-2"
                    response(access = "access-2", refresh = "refresh-2")
                }
                StarMusicApiPaths.TRACKS -> {
                    if (request.headers["Authorization"] == "Bearer access-1") CloudHttpResponse(401, "")
                    else CloudHttpResponse(200, "{}")
                }
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        store.failVerifiedFlush = true

        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertTrue(client.isLoggedIn, "轮换令牌落盘失败不能清掉旧会话")
        assertTrue(store.values.values.any { "refresh-1" in it })
        assertFalse(store.values.values.any { "refresh-2" in it })
        assertEquals(CloudAuthErrorCode.STORAGE_FAILED, client.lastError?.code)

        store.failVerifiedFlush = false
        assertEquals(200, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertTrue(store.values.values.any { "refresh-2" in it })
        assertEquals("access-2", access)
    }

    @Test
    fun logoutFailureKeepsSessionAndColdStartDoesNotRestoreAfterSuccess() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.AUTH_LOGOUT -> CloudHttpResponse(204, "")
                StarMusicApiPaths.QUOTA -> CloudHttpResponse(200, """{"quotaBytes":100,"usedBytes":0,"pendingBytes":0,"remainingBytes":100}""")
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        store.failVerifiedFlush = true

        client.logout()

        assertTrue(client.isLoggedIn, "退出落盘失败不能假装已退出")
        assertEquals(CloudAuthErrorCode.LOGOUT_FAILED, client.lastError?.code)
        assertTrue(store.values.containsKey("session"))

        store.failVerifiedFlush = false
        client.logout()
        assertFalse(client.isLoggedIn)
        val restarted = StarMusicCloudSdk(transport, store, { ROOT })
        restarted.preload()
        assertFalse(restarted.isLoggedIn)
        assertFalse(restarted.restoreSession())
    }

    @Test
    fun endpointChangeNeverSendsExistingTokensToAnotherServer() = runTest {
        var server = ROOT
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.TRACKS -> {
                    server = "https://another.example.test"
                    CloudHttpResponse(401, "")
                }
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { server })
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertNull(client.user)
        assertNull(client.session?.serverUrl)
        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertFalse(client.restoreSession())
        client.logout()
        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests.all { it.url.startsWith(ROOT) })
    }

    @Test
    fun queuedRequestCannotUseANewSessionForTheSameUser() = runTest {
        val store = MemoryStore()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var tracks = 0
        var logins = 0
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response(access = "access-${++logins}")
                StarMusicApiPaths.AUTH_LOGOUT -> CloudHttpResponse(204, "")
                StarMusicApiPaths.TRACKS -> {
                    tracks++
                    started.complete(Unit)
                    release.await()
                    CloudHttpResponse(200, "{}")
                }
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val blocking = async(start = CoroutineStart.UNDISPATCHED) { client.request("GET", StarMusicApiPaths.TRACKS) }
        started.await()
        val logout = async(start = CoroutineStart.UNDISPATCHED) { client.logout() }
        val relogin = async(start = CoroutineStart.UNDISPATCHED) { client.login("alice@example.test", PASSWORD) }
        val stale = async(start = CoroutineStart.UNDISPATCHED) { client.request("GET", StarMusicApiPaths.TRACKS) }
        release.complete(Unit)
        assertEquals(200, blocking.await().status)
        logout.await()
        assertTrue(relogin.await())
        assertEquals(401, stale.await().status)
        assertEquals(1, tracks)
        assertEquals(2, logins)
    }

    @Test
    fun rejectsImplicitOrInsecureServerAddresses() = runTest {
        val transport = FakeTransport { error("Unexpected request") }
        var server = ""
        val client = StarMusicCloudSdk(transport, MemoryStore(), { server })
        listOf("", "//example.test", "http://example.test", "https://example.test/path", "https://example.test@other.test").forEach {
            server = it
            assertFalse(client.login("alice@example.test", PASSWORD))
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun refreshForDifferentUserInvalidatesSessionWithoutRetryingRequest() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.TRACKS -> CloudHttpResponse(401, "")
                StarMusicApiPaths.AUTH_REFRESH -> response(user = "user-2", access = "other-access", refresh = "other-refresh")
                else -> error("Unexpected request")
            }
        }
        var sessionChanges = 0
        val client = StarMusicCloudSdk(transport, store, { ROOT }, onSessionChanged = { sessionChanges++ })
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertNotNull(client.user)
        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertNull(client.user)
        assertEquals(1, transport.requests.count { it.url.endsWith(StarMusicApiPaths.TRACKS) })
        assertFalse(store.values.values.any { "refresh-1" in it || "other-refresh" in it })
        assertEquals(2, sessionChanges, "登录和刷新令牌失效清会话都必须通知应用镜像认证状态")
    }

    @Test
    fun refreshTokenRejectionNotifiesSessionChangeAndClearsUser() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url.removePrefix(ROOT)) {
                StarMusicApiPaths.AUTH_LOGIN -> response()
                StarMusicApiPaths.TRACKS -> CloudHttpResponse(401, "")
                StarMusicApiPaths.AUTH_REFRESH -> CloudHttpResponse(401, "")
                else -> error("Unexpected request")
            }
        }
        var sessionChanges = 0
        val client = StarMusicCloudSdk(transport, store, { ROOT }, onSessionChanged = { sessionChanges++ })
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertEquals(401, client.request("GET", StarMusicApiPaths.TRACKS).status)
        assertNull(client.user)
        assertFalse(client.isLoggedIn)
        assertEquals(2, sessionChanges)
        assertEquals(1, transport.requests.count { it.url.endsWith(StarMusicApiPaths.AUTH_REFRESH) })
    }

    @Test
    fun legacyUploadUsesOnlyTheVerifiedSessionServerAndCurrentGeneration() = runTest {
        val transport = FakeTransport(legacyUploads = true) { request ->
            assertEquals(ROOT + StarMusicApiPaths.AUTH_LOGIN, request.url)
            response()
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertEquals(401, client.uploadRequest(ROOT, 0, SIZE) { _, _ -> error("Unexpected upload") }.status)
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        assertEquals(401, client.uploadRequest("https://cos.test", generation, SIZE) { _, _ -> error("Unexpected upload") }.status)
        assertEquals(401, client.uploadRequest(ROOT, generation - 1, SIZE) { _, _ -> error("Unexpected upload") }.status)
        var attempts = 0
        val upload = client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
            attempts++
            assertEquals(ROOT + StarMusicApiPaths.UPLOADS, url)
            assertEquals("Bearer access-1", authorization)
            CloudHttpResponse(201, "{}")
        }
        assertEquals(201, upload.status)
        assertEquals(1, attempts)
        assertEquals(2, transport.requests.size)
        assertEquals(ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS, transport.requests.last().url)
    }

    @Test
    fun legacyUploadRetriesOnlyAnExplicit401OnceWithRefreshedSession() = runTest {
        val transport = FakeTransport(legacyUploads = true) { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.AUTH_REFRESH -> response(access = "access-2", refresh = "refresh-2")
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        val requests = mutableListOf<Pair<String, String>>()
        val upload = client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
            requests += url to authorization
            if (requests.size == 1) CloudHttpResponse(401, "") else CloudHttpResponse(201, "{}")
        }
        assertEquals(201, upload.status)
        assertEquals(listOf(
            ROOT + StarMusicApiPaths.UPLOADS to "Bearer access-1",
            ROOT + StarMusicApiPaths.UPLOADS to "Bearer access-2",
        ), requests)
        assertEquals(1, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
        assertEquals(generation, client.generation)
    }

    @Test
    fun legacyUploadNeverRetriesAmbiguousOutcomesOrOtherHttpFailures() = runTest {
        val transport = FakeTransport(legacyUploads = true) { response() }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        for (status in listOf(201, 403, 413, 429, 500, 503)) {
            var attempts = 0
            val upload = client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
                attempts++
                CloudHttpResponse(status, "")
            }
            assertEquals(status, upload.status)
            assertEquals(1, attempts)
        }
        var attempts = 0
        assertFailsWith<IllegalStateException> {
            client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
                attempts++
                error("Response lost")
            }
        }
        assertFailsWith<CancellationException> {
            client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
                attempts++
                throw CancellationException("Cancelled")
            }
        }
        assertEquals(2, attempts)
        assertEquals(9, transport.requests.size)
    }

    @Test
    fun legacyUploadStopsAfterSecond401WithoutMoreWrites() = runTest {
        val transport = FakeTransport(legacyUploads = true) { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.AUTH_REFRESH -> response(access = "access-2", refresh = "refresh-2")
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        var attempts = 0
        val upload = client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
            attempts++
            CloudHttpResponse(401, "")
        }
        assertEquals(401, upload.status)
        assertEquals(2, attempts)
        assertEquals(1, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
        assertNull(client.user)
    }

    @Test
    fun inFlightLegacyUploadDoesNotBlockLogoutOrRetryUnderReplacementSession() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var logins = 0
        val transport = FakeTransport(legacyUploads = true) { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response(access = "access-${++logins}")
                ROOT + StarMusicApiPaths.AUTH_LOGOUT -> CloudHttpResponse(204, "")
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        var attempts = 0
        val upload = async(start = CoroutineStart.UNDISPATCHED) {
            client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
                attempts++
                assertEquals(ROOT + StarMusicApiPaths.UPLOADS, url)
                assertEquals("Bearer access-1", authorization)
                started.complete(Unit)
                release.await()
                CloudHttpResponse(401, "")
            }
        }
        started.await()
        client.logout()
        assertTrue(client.login("alice@example.test", PASSWORD))
        assertNotEquals(generation, client.generation)
        release.complete(Unit)
        assertFailsWith<CancellationException> { upload.await() }
        assertEquals(1, attempts)
        assertEquals(0, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
    }

    @Test
    fun legacyUploadNeverRetriesIfConfiguredServerChanges() = runTest {
        var server = ROOT
        val transport = FakeTransport(legacyUploads = true) { response() }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { server })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        var attempts = 0
        assertFailsWith<CancellationException> {
            client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
                attempts++
                assertEquals(ROOT + StarMusicApiPaths.UPLOADS, url)
                assertEquals("Bearer access-1", authorization)
                server = "https://another.example.test"
                CloudHttpResponse(401, "")
            }
        }
        assertEquals(1, attempts)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun directUploadRefreshesOnlyControlGrantAndNeverSendsSessionTokenToNode() = runTest {
        val store = MemoryStore()
        val transport = FakeTransport { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.AUTH_REFRESH -> response(access = "access-2", refresh = "refresh-2")
                ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS -> {
                    assertEquals("POST", request.method)
                    assertEquals("application/json", request.headers["Content-Type"])
                    assertEquals(UploadGrantRequest(SIZE), json.decodeFromString<UploadGrantRequest>(request.body!!))
                    when (request.headers["Authorization"]) {
                        "Bearer access-1" -> CloudHttpResponse(401, "")
                        "Bearer access-2" -> grant()
                        else -> error("Unexpected control token")
                    }
                }
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, store, { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        var attempts = 0
        val upload = client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
            attempts++
            assertEquals(MEDIA, url)
            assertEquals("Bearer $ticket", authorization)
            CloudHttpResponse(201, "{}")
        }
        assertEquals(201, upload.status)
        assertEquals(1, attempts)
        assertEquals(2, transport.requests.count { it.url == ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS })
        assertEquals(1, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
        assertEquals(generation, client.generation)
        assertFalse(store.values.values.any { ticket in it })
    }

    @Test
    fun directSameOriginGrantStillUsesOnlyTheUploadTicket() = runTest {
        val target = ROOT + StarMusicApiPaths.MEDIA_UPLOAD
        val transport = FakeTransport { request ->
            if (request.url == ROOT + StarMusicApiPaths.AUTH_LOGIN) response() else grant(target)
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val upload = client.uploadRequest(ROOT, client.generation, SIZE) { url, authorization ->
            assertEquals(target, url)
            assertEquals("Bearer $ticket", authorization)
            CloudHttpResponse(201, "{}")
        }
        assertEquals(201, upload.status)
    }

    @Test
    fun onlyUnsupportedGrantEndpointFallsBackToLegacySameOriginUpload() = runTest {
        var grantStatus = 404
        val transport = FakeTransport { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS -> CloudHttpResponse(grantStatus, "")
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        for (status in listOf(404, 501)) {
            grantStatus = status
            var calls = 0
            val upload = client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
                calls++
                assertEquals(ROOT + StarMusicApiPaths.UPLOADS, url)
                assertEquals("Bearer access-1", authorization)
                CloudHttpResponse(201, "{}")
            }
            assertEquals(201, upload.status)
            assertEquals(1, calls)
        }
        for (status in listOf(400, 402, 403, 409, 413, 429, 500, 502, 503, 507)) {
            grantStatus = status
            assertEquals(status, client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
                error("Unexpected raw upload")
            }.status)
        }
    }

    @Test
    fun directUploadNeverRetriesOrFallsBackAfterRawRequest() = runTest {
        val transport = FakeTransport { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS -> grant()
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        for (status in listOf(401, 403, 409, 410, 413, 429, 500, 503)) {
            var attempts = 0
            val upload = client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
                attempts++
                assertEquals(MEDIA, url)
                assertEquals("Bearer $ticket", authorization)
                CloudHttpResponse(status, "")
            }
            assertEquals(status, upload.status)
            assertEquals(1, attempts)
        }
        var attempts = 0
        assertFailsWith<IllegalStateException> {
            client.uploadRequest(ROOT, generation, SIZE) { _, _ ->
                attempts++
                error("Response lost")
            }
        }
        assertEquals(1, attempts)
        assertEquals(0, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
        assertEquals(generation, client.generation)
        assertNotNull(client.user)
    }

    @Test
    fun rejectsInvalidUploadGrantBeforeSendingAnyBytes() = runTest {
        var grantResponse = grant()
        val transport = FakeTransport { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS -> grantResponse
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        for (invalid in listOf(
            grant("https://other.test/api/v1/media/upload"),
            grant("https://media-a.example.test:444/api/v1/media/upload"),
            grant("https://media-a.example.test/api/v1/uploads"),
            grant("$MEDIA?ticket=$ticket"),
            grant("$MEDIA#fragment"),
            grant(token = "short-ticket"),
            grant(token = "a".repeat(42) + "."),
            grant(expiresAt = 0L),
        )) {
            grantResponse = invalid
            assertFailsWith<IllegalArgumentException> {
                client.uploadRequest(ROOT, generation, SIZE) { _, _ -> error("Unexpected raw upload") }
            }
        }
        grantResponse = CloudHttpResponse(201, "{}")
        assertFailsWith<IllegalArgumentException> {
            client.uploadRequest(ROOT, generation, SIZE) { _, _ -> error("Unexpected raw upload") }
        }
    }

    @Test
    fun inFlightDirectUploadDoesNotBlockLogoutOrUseReplacementSession() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val transport = FakeTransport { request ->
            when (request.url) {
                ROOT + StarMusicApiPaths.AUTH_LOGIN -> response()
                ROOT + StarMusicApiPaths.AUTH_LOGOUT -> CloudHttpResponse(204, "")
                ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS -> grant()
                else -> error("Unexpected request")
            }
        }
        val client = StarMusicCloudSdk(transport, MemoryStore(), { ROOT })
        assertTrue(client.login("alice@example.test", PASSWORD))
        val generation = client.generation
        var attempts = 0
        val upload = async(start = CoroutineStart.UNDISPATCHED) {
            client.uploadRequest(ROOT, generation, SIZE) { url, authorization ->
                attempts++
                assertEquals(MEDIA, url)
                assertEquals("Bearer $ticket", authorization)
                started.complete(Unit)
                release.await()
                CloudHttpResponse(401, "")
            }
        }
        started.await()
        client.logout()
        assertTrue(client.login("alice@example.test", PASSWORD))
        release.complete(Unit)
        assertFailsWith<CancellationException> { upload.await() }
        assertEquals(1, attempts)
        assertEquals(0, transport.requests.count { it.url == ROOT + StarMusicApiPaths.AUTH_REFRESH })
    }

    private class FakeTransport(
        private val legacyUploads: Boolean = false,
        private val respond: suspend (Request) -> CloudHttpResponse,
    ) : CloudTransport {
        val requests = mutableListOf<Request>()

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
        ): CloudHttpResponse {
            val request = Request(method, url, headers, body)
            requests += request
            if (legacyUploads && url == ROOT + StarMusicApiPaths.MEDIA_UPLOAD_GRANTS) {
                assertEquals("POST", method)
                assertEquals(UploadGrantRequest(SIZE), json.decodeFromString<UploadGrantRequest>(requireNotNull(body)))
                return CloudHttpResponse(404, "")
            }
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
        val values = mutableMapOf<String, String>()
        val unavailableKeys = mutableSetOf<String>()
        var failVerifiedFlush = false
        var failRemove = false
        override fun getString(key: String): String? = values[key]
        override fun entryState(key: String): CredentialAvailability = when {
            key in unavailableKeys && key in values -> CredentialAvailability.Unavailable
            key in values -> CredentialAvailability.Available
            else -> CredentialAvailability.Missing
        }
        override suspend fun putString(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) {
            if (failRemove) throw IllegalStateException("remove failed")
            values.remove(key)
        }
        override suspend fun preload() = Unit
        override suspend fun flush() = Unit
        override suspend fun flushVerified() {
            if (failVerifiedFlush) throw IllegalStateException("flush failed")
        }
    }

    private enum class Stage { CREDENTIALS, CODE, LOGGED_IN }

    private fun StarMusicCloudSdk.stage(): Stage = when {
        isLoggedIn -> Stage.LOGGED_IN
        awaitingCode -> Stage.CODE
        else -> Stage.CREDENTIALS
    }

    private companion object {
        const val ROOT = "https://example.test"
        const val PASSWORD = "a test password"
        const val SIZE = 100L
        const val MEDIA = "https://media-test.example.test/api/v1/media/upload"
        val ticket = "a".repeat(43)
        fun grant(url: String = MEDIA, token: String = ticket, expiresAt: Long = 42L) =
            CloudHttpResponse(201, json.encodeToString(UploadGrantResponse(url, token, expiresAt)))
        val json = Json { ignoreUnknownKeys = true }
        fun response(user: String = "user-1", access: String = "access-1", refresh: String = "refresh-1") =
            CloudHttpResponse(200, json.encodeToString(StarMusicAuthResponse(user, access, refresh, 1_800_000_000_000)))
    }
}

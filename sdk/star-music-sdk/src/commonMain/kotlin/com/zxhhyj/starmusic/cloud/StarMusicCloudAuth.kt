package com.zxhhyj.starmusic.cloud

import com.zxhhyj.music.protocol.StarMusicApiPaths
import com.zxhhyj.music.protocol.StarMusicMediaUrls
import com.zxhhyj.music.protocol.auth.StarMusicAuthResponse
import com.zxhhyj.music.protocol.auth.StarMusicCodeRequest
import com.zxhhyj.music.protocol.auth.StarMusicErrorResponse
import com.zxhhyj.music.protocol.auth.StarMusicLoginRequest
import com.zxhhyj.music.protocol.auth.StarMusicLogoutRequest
import com.zxhhyj.music.protocol.auth.StarMusicRefreshRequest
import com.zxhhyj.music.protocol.auth.StarMusicRegisterRequest
import com.zxhhyj.music.protocol.music.QuotaDto
import com.zxhhyj.music.protocol.music.UploadGrantRequest
import com.zxhhyj.music.protocol.music.UploadGrantResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/**
 * Star Music 云账号的会话引擎：登录 / 注册（验证码）/ 恢复 / 刷新 / 退出，以及带鉴权的请求与上传。
 *
 * 线程模型：所有会话变更都在 [lock] 里做；对外只暴露不可变快照，因此宿主可以从任意协程调用。
 * 生命周期：构造时不发请求，[preload] 之后才读存储；换账号靠 [generation] 让在途请求自行作废。
 * Session engine for Star Music cloud accounts. Every session mutation happens under [lock]; callers
 * only see immutable snapshots, so any coroutine may call in. Nothing is read before [preload], and
 * an account switch bumps [generation] so in-flight work is discarded.
 */
internal class StarMusicCloudAuth(
    private val transport: CloudTransport,
    private val storage: CloudStorage,
    private val serverUrl: () -> String,
    private val onEmailRemembered: (String) -> Unit = {},
    private val onSessionChanged: () -> Unit = {},
) {
    private val lock = Mutex()
    private var preloaded = false
    private var credentialRetryNeeded = false
    private var session: StoredSession? = null
    private var validated = false
    private var registration: PendingRegistration? = null

    var lastError: CloudAuthError? = null
        private set

    /** 每次会话实质变化（登录、退出、刷新令牌、被 401 清掉）都自增。 / Bumped on every meaningful session change. */
    var generation: Long = 0L
        private set

    /** 当前账号登录的服务器 origin；未验证或与配置不一致时为 null。 / Validated server origin of the session. */
    val sessionServerUrl: String?
        get() = session?.server?.takeIf { validated && it == serverRoot() }

    val user: CloudUser?
        get() = session?.takeIf { it.server == sessionServerUrl }?.let {
            CloudUser(id = it.tokens.userId, email = it.email)
        }

    /** 已从 Storm 恢复但尚未在线验证的会话身份，用于离线打开该账号自己的本地副本。 */
    val storedSession: CloudSession?
        get() = session?.takeIf { it.server == serverRoot() && it.tokens.isValid() }?.let {
            CloudSession(it.server, CloudUser(id = it.tokens.userId, email = it.email))
        }

    val isLoggedIn: Boolean get() = user != null

    /** 是否停留在「等待验证码」阶段（注册第二步）。 / Whether registration is waiting for the code. */
    val awaitingCode: Boolean
        get() = registration?.server == serverRoot() && registration != null

    fun clearError() {
        lastError = null
    }

    /** 放弃当前注册流程，回到凭据输入。 / Abandon the pending registration. */
    fun resetFlow() {
        registration = null
        lastError = null
    }

    suspend fun preload() = lock.withLock { preloadLocked() }

    suspend fun login(email: String, password: String): Boolean =
        authOperation(CloudAuthErrorCode.LOGIN_FAILED) {
            requireSessionCreationReady()
            val server = requireNotNull(serverRoot())
            val normalizedEmail = email.trim().lowercase()
            registration = null
            val response = post(
                server,
                StarMusicApiPaths.AUTH_LOGIN,
                StarMusicLoginRequest(normalizedEmail, password, deviceId()),
            )
            if (response.status !in 200..299) return@authOperation failHttp(response)
            acceptSession(server, normalizedEmail, json.decodeFromString<StarMusicAuthResponse>(response.body))
        }

    /** 注册第一步：请服务端发验证码。 / Registration step 1: ask the server for a code. */
    suspend fun requestRegistrationCode(email: String): Boolean =
        authOperation(CloudAuthErrorCode.REGISTER_FAILED) {
            val server = requireNotNull(serverRoot())
            val normalizedEmail = email.trim().lowercase()
            registration = null
            val response = post(server, StarMusicApiPaths.AUTH_CODE, StarMusicCodeRequest(normalizedEmail))
            if (response.status != 204) return@authOperation failHttp(response, CloudAuthErrorCode.REGISTER_FAILED)
            if (serverRoot() != server) return@authOperation false
            onEmailRemembered(normalizedEmail)
            registration = PendingRegistration(server, normalizedEmail)
            true
        }

    /** 注册第二步：用验证码 + 密码建立会话。 / Registration step 2: exchange the code for a session. */
    suspend fun completeRegistration(code: String, password: String): Boolean =
        authOperation(CloudAuthErrorCode.VERIFICATION_FAILED) {
            val pending = requireNotNull(registration?.takeIf { it.server == serverRoot() })
            requireSessionCreationReady()
            val response = post(
                pending.server,
                StarMusicApiPaths.AUTH_REGISTER,
                StarMusicRegisterRequest(pending.email, code.trim(), password, deviceId()),
            )
            if (response.status !in 200..299) {
                val failure = when (response.status) {
                    400, 401, 422 -> CloudAuthErrorCode.VERIFICATION_FAILED
                    else -> CloudAuthErrorCode.REGISTER_FAILED
                }
                return@authOperation failHttp(response, failure)
            }
            acceptSession(pending.server, pending.email, json.decodeFromString<StarMusicAuthResponse>(response.body))
        }

    /** 启动时恢复会话：先用配额接口验一次令牌，失败不抛异常。 / Restore at startup; validates the token once and never throws. */
    suspend fun restoreSession(): Boolean = authOperation(CloudAuthErrorCode.LOGIN_FAILED) {
        if (registration?.server == serverRoot() && registration != null) return@authOperation false
        val current = session ?: return@authOperation false
        if (current.server != serverRoot()) {
            clearSessionLocked()
            return@authOperation false
        }
        if (validated) return@authOperation true
        val response = authorizedRequestLocked(current, "GET", StarMusicApiPaths.QUOTA, null)
        if (response.status in 200..299 && session?.server == serverRoot() && session != null) {
            json.decodeFromString<QuotaDto>(response.body)
            validated = true
            true
        } else {
            if (response.status == 403 && current.server == serverRoot()) clearSessionLocked()
            false
        }
    }

    /** 退出登录：本地先清，再尽力通知服务端。 / Clear locally first, then tell the server on a best-effort basis. */
    suspend fun logout(): Unit = lock.withLock {
        lastError = null
        preloadLocked()
        val current = session
        try {
            clearSessionLocked()
        } catch (_: CredentialUnavailableException) {
            lastError = CloudAuthError(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE)
            return@withLock
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lastError = CloudAuthError(CloudAuthErrorCode.LOGOUT_FAILED)
            return@withLock
        }
        if (current != null && current.server == serverRoot()) {
            notifyLogout(current)
        }
    }

    // 退出登录通知必须在调用方取消后仍尽力完成，因此在非清理路径有意使用 NonCancellable。
    // Logout notification must best-effort finish after caller cancellation, so NonCancellable is intentional outside cleanup.
    @Suppress("level:nonCancellableCleanup")
    private suspend fun notifyLogout(current: StoredSession) {
        withContext(NonCancellable) {
            try {
                val response = post(
                    current.server,
                    StarMusicApiPaths.AUTH_LOGOUT,
                    StarMusicLogoutRequest(current.refreshToken),
                )
                if (response.status !in 200..299 && response.status != 401) failHttp(response)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                lastError = CloudAuthError(CloudAuthErrorCode.LOGOUT_FAILED)
            }
        }
    }

    /** 带鉴权的媒体 API 请求；未登录时返回 401，不抛异常。 / Authorized media request; returns 401 instead of throwing when signed out. */
    suspend fun request(method: String, path: String, body: String? = null): CloudHttpResponse {
        require(path.startsWith("/api/v1/") && path.none { it <= '\u001f' || it == '\\' || it == '#' })
        val expected = session?.takeIf { validated && it.server == serverRoot() }
            ?: return CloudHttpResponse(401, "")
        val snapshot = generation
        return lock.withLock {
            val current = session?.takeIf {
                validated && generation == snapshot && it.server == serverRoot() &&
                    it.server == expected.server && it.tokens.userId == expected.tokens.userId
            } ?: return@withLock CloudHttpResponse(401, "")
            authorizedRequestLocked(current, method, path, body)
        }
    }

    /**
     * 两步上传：先要票据，再把字节直传到对象存储；服务端不支持票据时回退到旧的上传端点。
     * 调用方只负责真正发字节，鉴权头与账号一致性由这里保证。
     * Two-step upload: fetch a grant, then push bytes straight to object storage, falling back to the
     * legacy upload endpoint when grants are unsupported. The caller only sends the bytes.
     */
    suspend fun uploadRequest(
        expectedServer: String,
        expectedGeneration: Long,
        sizeBytes: Long,
        send: suspend (url: String, authorization: String) -> CloudHttpResponse,
    ): CloudHttpResponse {
        require(sizeBytes > 0)
        fun currentSession(): StoredSession? = session?.takeIf {
            validated && it.server == expectedServer && it.server == serverRoot() &&
                generation == expectedGeneration
        }
        val grantResponse = lock.withLock {
            val active = currentSession() ?: return CloudHttpResponse(401, "")
            authorizedRequestLocked(
                active,
                "POST",
                StarMusicApiPaths.MEDIA_UPLOAD_GRANTS,
                json.encodeToString(UploadGrantRequest(sizeBytes)),
            )
        }
        if (grantResponse.status == 401) return CloudHttpResponse(401, grantResponse.body)
        currentCoroutineContext().ensureActive()
        if (currentSession() == null) throw CancellationException("Account changed")
        // A busy grant service must not shift the file body onto the control origin.
        if (grantResponse.status in listOf(404, 501)) {
            return legacyUploadRequest(::currentSession, send)
        }
        if (grantResponse.status !in 200..299) return grantResponse
        val grant = json.decodeFromString<UploadGrantResponse>(grantResponse.body)
        require(StarMusicMediaUrls.isUploadUrl(expectedServer, grant.url))
        require(StarMusicMediaUrls.isUploadTicket(grant.ticket) && grant.expiresAt > 0)
        val response = send(grant.url, "Bearer ${grant.ticket}")
        currentCoroutineContext().ensureActive()
        if (currentSession() == null) throw CancellationException("Account changed")
        return response
    }

    private suspend fun legacyUploadRequest(
        currentSession: () -> StoredSession?,
        send: suspend (url: String, authorization: String) -> CloudHttpResponse,
    ): CloudHttpResponse {
        var active = lock.withLock { currentSession() } ?: return CloudHttpResponse(401, "")

        suspend fun submit(): CloudHttpResponse {
            currentCoroutineContext().ensureActive()
            if (currentSession() == null) throw CancellationException("Account changed")
            val response = send(active.server + StarMusicApiPaths.UPLOADS, "Bearer ${active.tokens.accessToken}")
            currentCoroutineContext().ensureActive()
            if (currentSession() == null) throw CancellationException("Account changed")
            return response
        }

        val response = submit()
        // 只有旧上传端点的鉴权拒绝（写之前）才允许重试一次。 / Only a pre-write auth rejection permits one retry.
        if (response.status != 401) return response
        active = lock.withLock {
            val latest = currentSession() ?: return@withLock null
            if (latest.tokens != active.tokens) latest else refreshLocked(latest)
        } ?: return response

        val retried = submit()
        if (retried.status == 401) {
            lock.withLock {
                if (currentSession()?.tokens == active.tokens) clearSessionLocked()
            }
        }
        return retried
    }

    private suspend fun preloadLocked() {
        if (preloaded && !credentialRetryNeeded) return
        storage.preload()
        val sessionState = storage.entryState(KEY_SESSION)
        val deviceState = storage.entryState(KEY_DEVICE)
        credentialRetryNeeded = sessionState == CredentialAvailability.Unavailable ||
            deviceState == CredentialAvailability.Unavailable
        session = if (sessionState == CredentialAvailability.Available) {
            storage.getString(KEY_SESSION)?.let { saved ->
                runCatching { json.decodeFromString<StoredSession>(saved) }.getOrNull()
            }?.takeIf { it.tokens.isValid() }
        } else {
            null
        }
        preloaded = true
    }

    private suspend fun authOperation(code: CloudAuthErrorCode, action: suspend () -> Boolean): Boolean =
        lock.withLock {
            lastError = null
            try {
                preloadLocked()
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: CredentialUnavailableException) {
                lastError = CloudAuthError(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE)
                false
            } catch (_: CredentialStorageException) {
                lastError = CloudAuthError(CloudAuthErrorCode.STORAGE_FAILED)
                false
            } catch (_: Exception) {
                lastError = CloudAuthError(code)
                false
            }
        }

    private fun requireCredentialAvailable(key: String) {
        if (storage.entryState(key) == CredentialAvailability.Unavailable) {
            throw CredentialUnavailableException()
        }
    }

    /** 建立新会话前先确认现有密文可读，避免服务端已创建账号而本地无法保存。 */
    private fun requireSessionCreationReady() {
        requireCredentialAvailable(KEY_SESSION)
        requireCredentialAvailable(KEY_DEVICE)
    }

    // 设备凭据写入必须原子完成，不能因调用方取消留下半写状态，这是有意的非清理路径 NonCancellable。
    // Device credential persistence must finish atomically even if the caller is cancelled; NonCancellable is intentional outside cleanup.
    @Suppress("level:nonCancellableCleanup")
    private suspend fun deviceId(): String {
        when (storage.entryState(KEY_DEVICE)) {
            CredentialAvailability.Unavailable ->
                throw CredentialUnavailableException()
            CredentialAvailability.Available -> return storage.getString(KEY_DEVICE)
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Device credential is unreadable")
            CredentialAvailability.Missing -> Unit
        }
        val id = Random.nextLong().toULong().toString(16) + "-" + Random.nextLong().toULong().toString(16)
        withContext(NonCancellable) {
            try {
                storage.putString(KEY_DEVICE, id)
                storage.flushVerified()
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                try {
                    storage.remove(KEY_DEVICE)
                    storage.flushVerified()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                throw CredentialStorageException(error)
            }
        }
        return id
    }

    private suspend fun acceptSession(server: String, email: String, tokens: StarMusicAuthResponse): Boolean {
        if (serverRoot() != server) return false
        if (!tokens.isValid()) {
            lastError = CloudAuthError(CloudAuthErrorCode.MISSING_TOKEN)
            return false
        }
        validated = false
        generation++
        saveSession(StoredSession(server, email, tokens))
        onEmailRemembered(email)
        registration = null
        validated = true
        return true
    }

    private suspend fun authorizedRequestLocked(
        current: StoredSession,
        method: String,
        path: String,
        body: String?,
    ): CloudHttpResponse {
        var active = current
        var response = sendAuthorized(active, method, path, body)
        if (active.server != serverRoot()) return CloudHttpResponse(401, "")
        if (response.status == 401) {
            active = refreshLocked(active) ?: return response
            response = sendAuthorized(active, method, path, body)
            if (active.server != serverRoot()) return CloudHttpResponse(401, "")
            if (response.status == 401) clearSessionLocked()
        }
        return response
    }

    private suspend fun refreshLocked(current: StoredSession): StoredSession? {
        if (current.server != serverRoot()) return null
        if (storage.entryState(KEY_SESSION) == CredentialAvailability.Unavailable) {
            lastError = CloudAuthError(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE)
            return null
        }
        val response = post(
            current.server,
            StarMusicApiPaths.AUTH_REFRESH,
            StarMusicRefreshRequest(current.refreshToken),
        )
        if (current.server != serverRoot()) return null
        if (response.status !in 200..299) {
            if (response.status == 401 || response.status == 403) clearSessionLocked()
            return null
        }
        val tokens = json.decodeFromString<StarMusicAuthResponse>(response.body)
        if (!tokens.isValid() || tokens.userId != current.tokens.userId) {
            clearSessionLocked()
            return null
        }
        val updated = current.copy(tokens = tokens)
        return try {
            saveSession(updated)
            updated
        } catch (_: CredentialUnavailableException) {
            lastError = CloudAuthError(CloudAuthErrorCode.CREDENTIAL_UNAVAILABLE)
            null
        } catch (_: CredentialStorageException) {
            lastError = CloudAuthError(CloudAuthErrorCode.STORAGE_FAILED)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 轮换后的令牌没有可靠落盘时不能冒充成功，保留旧会话等待下次刷新。
            lastError = CloudAuthError(CloudAuthErrorCode.STORAGE_FAILED)
            null
        }
    }

    private suspend fun sendAuthorized(
        current: StoredSession,
        method: String,
        path: String,
        body: String?,
    ): CloudHttpResponse {
        if (current.server != serverRoot()) return CloudHttpResponse(401, "")
        return transport.request(
            method = method,
            url = current.server + path,
            headers = buildMap {
                put("Authorization", "Bearer ${current.tokens.accessToken}")
                if (body != null) put("Content-Type", "application/json")
            },
            body = body,
        )
    }

    private suspend inline fun <reified T> post(server: String, path: String, body: T): CloudHttpResponse {
        require(serverRoot() == server)
        return transport.request("POST", server + path, jsonHeaders, json.encodeToString(body))
    }

    /** 公开 GET 请求（如拉取在售套餐），不要求当前已登录。 / Public GET request that does not require a session. */
    suspend fun publicGet(path: String): CloudHttpResponse {
        val server = serverRoot() ?: throw CloudHttpException(400, "Invalid server URL")
        return transport.request("GET", server + path, emptyMap(), null)
    }

    // 会话落盘必须原子完成，不能因调用方取消留下半写状态，这是有意的非清理路径 NonCancellable。
    // Session persistence must finish atomically even if the caller is cancelled; NonCancellable is intentional outside cleanup.
    @Suppress("level:nonCancellableCleanup")
    private suspend fun saveSession(value: StoredSession) = withContext(NonCancellable) {
        if (storage.entryState(KEY_SESSION) == CredentialAvailability.Unavailable) {
            throw CredentialUnavailableException()
        }
        val previous = session
        val previousRaw = storage.getString(KEY_SESSION)
        try {
            storage.putString(KEY_SESSION, json.encodeToString(value))
            storage.flushVerified()
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            // 恢复旧值，失败只报告为整体失败，不能让内存与持久化状态分叉。
            try {
                if (previousRaw != null) {
                    storage.putString(KEY_SESSION, previousRaw)
                } else {
                    storage.remove(KEY_SESSION)
                }
                storage.flushVerified()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            throw CredentialStorageException(error)
        }
        session = value
        onSessionChanged()
    }

    // 清理会话落盘必须原子完成，不能因调用方取消留下半写状态，这是有意的非清理路径 NonCancellable。
    // Session clearing must finish atomically even if the caller is cancelled; NonCancellable is intentional outside cleanup.
    @Suppress("level:nonCancellableCleanup")
    private suspend fun clearSessionLocked() = withContext(NonCancellable) {
        if (storage.entryState(KEY_SESSION) == CredentialAvailability.Unavailable) {
            throw CredentialUnavailableException()
        }
        val previous = session
        val previousRaw = storage.getString(KEY_SESSION)
        try {
            storage.remove(KEY_SESSION)
            storage.flushVerified()
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            try {
                if (previousRaw != null) storage.putString(KEY_SESSION, previousRaw)
                storage.flushVerified()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            throw CredentialStorageException(error)
        }
        validated = false
        if (previous != null) generation++
        session = null
        registration = null
        onSessionChanged()
    }

    private fun failHttp(
        response: CloudHttpResponse,
        code: CloudAuthErrorCode = CloudAuthErrorCode.HTTP,
    ): Boolean {
        lastError = CloudAuthError(
            code = code,
            httpStatus = response.status,
            serverMessage = runCatching {
                json.decodeFromString<StarMusicErrorResponse>(response.body).error
            }.getOrNull(),
        )
        return false
    }

    private fun serverRoot(): String? {
        val url = serverUrl().trim().trimEnd('/')
        val match = originPattern.matchEntire(url) ?: return null
        val (rawScheme, rawHost, rawPort) = match.destructured
        val scheme = rawScheme.lowercase()
        val host = rawHost.lowercase()
        val port = rawPort.toIntOrNull()
        if (rawPort.isNotEmpty() && (port == null || port !in 1..65535)) return null
        // 明文 HTTP 只允许本机回环，避免把令牌暴露在局域网上。 / Plain HTTP is loopback-only.
        if (scheme == "http" && host != "localhost" && host != "127.0.0.1" && host != "[::1]") return null
        val defaultPort = if (scheme == "https") 443 else 80
        return "$scheme://$host" + if (port == null || port == defaultPort) "" else ":$port"
    }

    private fun StarMusicAuthResponse.isValid(): Boolean =
        userId.isNotBlank() && accessToken.isNotBlank() && refreshToken.isNotBlank()

    private data class PendingRegistration(val server: String, val email: String)

    private class CredentialUnavailableException : Exception()

    private class CredentialStorageException(cause: Throwable? = null) : Exception(cause)

    private companion object {
        const val KEY_SESSION = "session"
        const val KEY_DEVICE = "device_id"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val jsonHeaders = mapOf("Content-Type" to "application/json")
        val originPattern = Regex(
            "(https?)://(\\[[0-9A-Fa-f:.]+\\]|[A-Za-z0-9.-]+)(?::([0-9]{1,5}))?",
            RegexOption.IGNORE_CASE,
        )
    }
}

/** Star Music 持久化的真实会话结构；迁移明文判断必须验证该结构而非字符串形态。 */
@Serializable
internal data class StoredSession(
    val server: String,
    val email: String,
    val tokens: StarMusicAuthResponse,
) {
    val refreshToken: String get() = tokens.refreshToken
}

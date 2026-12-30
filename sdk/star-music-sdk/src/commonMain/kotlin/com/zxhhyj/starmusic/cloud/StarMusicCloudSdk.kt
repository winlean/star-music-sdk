package com.zxhhyj.starmusic.cloud

import com.zxhhyj.music.protocol.music.CreateOrderResponse
import com.zxhhyj.music.protocol.music.OrderDto
import com.zxhhyj.music.protocol.music.OrderListResponse
import com.zxhhyj.music.protocol.music.PlanListResponse
import com.zxhhyj.music.protocol.music.PlaybackResponse
import com.zxhhyj.music.protocol.music.QuotaDto
import com.zxhhyj.music.protocol.music.RestoreHuaweiIapResponse
import com.zxhhyj.music.protocol.music.SearchResponse
import com.zxhhyj.music.protocol.music.SubscriptionResponse
import com.zxhhyj.music.protocol.music.TrackDto
import com.zxhhyj.music.protocol.music.TrackListResponse
import com.zxhhyj.music.protocol.music.UsageResponse
import com.zxhhyj.music.protocol.music.VerifyHuaweiIapResponse

/**
 * Star Music 云服务 SDK 的入口。
 *
 * 宿主只需要提供三样东西：HTTP 传输、会话存储、以及当前服务器地址（用户可以改）。
 * SDK 自己负责登录态、令牌刷新、账号切换、媒体接口与两步上传，不依赖 Compose、SAE 或任何
 * 具体平台 API——Android / 鸿蒙 / Web / JVM 用同一份代码。
 *
 * Entry point of the Star Music cloud SDK. The host supplies an HTTP transport, a session store and
 * the current server URL; the SDK owns session state, token refresh, account switches, media calls
 * and the two-step upload. No Compose, SAE or platform APIs, so every client shares this code.
 *
 * ```kotlin
 * val sdk = StarMusicCloudSdk(transport, storage, serverUrl = { settings.musicServerUrl })
 * sdk.preload()
 * if (sdk.restoreSession()) { sdk.tracks() }
 * ```
 */
class StarMusicCloudSdk(
    transport: CloudTransport,
    storage: CloudStorage,
    serverUrl: () -> String,
    onEmailRemembered: (String) -> Unit = {},
    onSessionChanged: () -> Unit = {},
) {
    private val auth = StarMusicCloudAuth(transport, storage, serverUrl, onEmailRemembered, onSessionChanged)
    private val media = StarMusicCloudMedia(auth)

    /** 当前会话；未登录或服务器地址被改掉时为 null。 / Current session, null when signed out or the server changed. */
    val session: CloudSession?
        get() {
            val server = auth.sessionServerUrl ?: return null
            val user = auth.user ?: return null
            return CloudSession(server, user)
        }

    val user: CloudUser? get() = auth.user
    val isLoggedIn: Boolean get() = auth.isLoggedIn

    /** 从存储恢复但尚未在线验证的身份；离线冷启动时用于确认本地下载的账号归属。 */
    val storedSession: CloudSession? get() = auth.storedSession

    /** 会话代数：登录 / 退出 / 刷新令牌都会自增，宿主可以用它丢弃在途结果。 / Session generation. */
    val generation: Long get() = auth.generation

    /** 注册流程是否停在「等验证码」这一步。 / Whether registration is waiting for a code. */
    val awaitingCode: Boolean get() = auth.awaitingCode

    /** 最近一次认证失败的分类；成功或 [clearError] 后清空。 / Last auth failure, cleared on success. */
    val lastError: CloudAuthError? get() = auth.lastError

    fun clearError() = auth.clearError()

    /** 放弃注册流程，回到账号密码输入。 / Abandon registration and go back to credentials. */
    fun resetAuthFlow() = auth.resetFlow()

    suspend fun preload() = auth.preload()

    suspend fun login(email: String, password: String): Boolean = auth.login(email, password)

    suspend fun requestRegistrationCode(email: String): Boolean = auth.requestRegistrationCode(email)

    suspend fun completeRegistration(code: String, password: String): Boolean =
        auth.completeRegistration(code, password)

    suspend fun restoreSession(): Boolean = auth.restoreSession()

    suspend fun logout() = auth.logout()

    /** 带鉴权的原始请求；未登录返回 401 而不抛异常。 / Authorized raw request; 401 instead of throwing. */
    suspend fun request(method: String, path: String, body: String? = null): CloudHttpResponse =
        auth.request(method, path, body)

    /** 一次性取某一页曲目。 / Fetch one page of tracks. */
    suspend fun tracks(cursor: String? = null): TrackListResponse = media.tracks(cursor)

    /** 取播放地址（已校验同源与票据格式）。 / Resolve a playback URL (origin and ticket validated). */
    suspend fun play(trackId: String): PlaybackResponse = media.play(trackId)

    /** 当前账号的空间配额。 / Quota of the signed-in account. */
    suspend fun quota(): QuotaDto = media.quota()

    /** 每日流量明细（默认当前月份）。 */
    suspend fun usage(from: String? = null, to: String? = null): UsageResponse = media.usage(from, to)

    /** 原文件下载地址（下载授权）。 */
    suspend fun download(trackId: String): PlaybackResponse = media.download(trackId)

    /** 软删除云端曲目；已删除时幂等成功。 */
    suspend fun deleteTrack(trackId: String) = media.delete(trackId)

    /** 服务端搜索曲目。 / Server-side track search. */
    suspend fun search(query: String): SearchResponse = media.search(query)

    /** 曲目歌词原文；没有歌词返回 null。 / Lyrics text, null when the track has none. */
    suspend fun lyrics(trackId: String): String? = media.lyrics(trackId)

    /** 在售套餐列表。 / Active plans offered by the server. */
    suspend fun plans(): PlanListResponse = media.plans()

    /** 当前账号的订阅状态。 / Current subscription of the signed-in account. */
    suspend fun subscription(): SubscriptionResponse = media.subscription()

    /** 创建会员订单。 / Create a membership order for the given plan and channel. */
    suspend fun createOrder(plan: String, channel: String): CreateOrderResponse = media.createOrder(plan, channel)

    /** 当前账号的订单列表。 / Recent orders of the signed-in account. */
    suspend fun orders(): OrderListResponse = media.orders()

    /** 查询单个订单状态。 / Query a single order by ID. */
    suspend fun order(id: String): OrderDto = media.order(id)

    /** 校验华为 IAP 凭证并完成订单履约。 / Verify Huawei IAP purchaseData and fulfill the order. */
    suspend fun verifyHuaweiIap(orderId: String, purchaseData: String): VerifyHuaweiIapResponse =
        media.verifyHuaweiIap(orderId, purchaseData)

    /** 恢复/补发华为 IAP 购买。 / Restore unfinished or active Huawei IAP purchases. */
    suspend fun restoreHuaweiIap(purchases: List<String>): RestoreHuaweiIapResponse =
        media.restoreHuaweiIap(purchases)

    /**
     * 上传：由宿主决定怎么把字节发到 [send] 给出的地址，SDK 负责取票据、校验账号并解析结果。
     * Upload: the host sends the bytes to the URL handed to [send]; the SDK owns grants, account checks and decoding.
     */
    suspend fun upload(
        sizeBytes: Long,
        send: suspend (url: String, authorization: String) -> CloudHttpResponse,
    ): TrackDto {
        require(sizeBytes > 0)
        return media.upload(sizeBytes, send)
    }

    /**
     * 取上传凭证后的原始响应，供自管进度的调用方使用。
     *
     * [expectedServer] / [expectedGeneration] 是调用方在发起上传前看到的会话快照：期间换过账号就返回 401，
     * 避免把文件写到另一个账号的目录下。不关心账号稳定的调用方直接传当前值即可。
     * Raw upload response for callers that manage progress. The expected server/generation are the
     * session snapshot taken before the upload; a mismatch returns 401 so bytes never land in another
     * account. Callers that do not guard can pass the current session values.
     */
    suspend fun uploadRequest(
        expectedServer: String,
        expectedGeneration: Long,
        sizeBytes: Long,
        send: suspend (url: String, authorization: String) -> CloudHttpResponse,
    ): CloudHttpResponse {
        require(sizeBytes > 0)
        return auth.uploadRequest(expectedServer, expectedGeneration, sizeBytes, send)
    }
}

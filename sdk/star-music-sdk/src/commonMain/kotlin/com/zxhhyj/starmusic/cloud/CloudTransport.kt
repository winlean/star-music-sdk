package com.zxhhyj.starmusic.cloud

/** 一次 HTTP 响应的最小表示；SDK 不关心底层是哪个引擎。 / Minimal HTTP response; the SDK does not care which engine produced it. */
data class CloudHttpResponse(
    val status: Int,
    val body: String,
)

/**
 * 宿主提供的 HTTP 传输。
 *
 * SDK 不绑定引擎（应用侧是 OkHttp / Network Kit / fetch，服务端脚本是 JDK HttpClient），
 * 只需要实现这一个方法。
 * Host-provided HTTP transport. The SDK only needs this single method, so the host can back it with
 * OkHttp, HarmonyOS Network Kit, the browser fetch API, or a JVM client.
 */
interface CloudTransport {
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): CloudHttpResponse
}

/** 服务端返回了非 2xx；[status] 用于上层映射成「未授权 / 限流 / 网络」等结构化错误。 / Non-2xx response. */
class CloudHttpException(
    val status: Int,
    val body: String = "",
) : Exception("Star Music HTTP $status")

/** 凭据条目的可读状态；暂时不可解密不能被当成不存在而覆盖或重新生成。 */
enum class CredentialAvailability {
    Missing,
    Available,
    Unavailable,
}

/**
 * 宿主提供的会话持久化。
 *
 * 只需要字符串读写与两个生命周期钩子：启动时 [preload] 把存储读入内存，退出前 [flush] 写回。
 * SDK 不假设底层是 SQLite、SharedPreferences 还是 localStorage。
 * Host-provided session storage: string access plus preload/flush hooks. The SDK makes no assumption
 * about whether it is backed by SQLite, SharedPreferences or localStorage.
 */
interface CloudStorage {
    fun getString(key: String): String?

    /** 返回条目状态；旧实现默认按是否读到明文推导。 */
    fun entryState(key: String): CredentialAvailability =
        if (getString(key) == null) CredentialAvailability.Missing else CredentialAvailability.Available

    suspend fun putString(key: String, value: String)
    suspend fun remove(key: String)
    suspend fun preload() {}
    suspend fun flush() {}

    /**
     * 写入并确认已经持久化。默认实现兼容只实现普通 flush 的测试/宿主；
     * 认证业务存储必须覆盖为校验落盘结果的实现。
     */
    suspend fun flushVerified() {
        flush()
    }
}

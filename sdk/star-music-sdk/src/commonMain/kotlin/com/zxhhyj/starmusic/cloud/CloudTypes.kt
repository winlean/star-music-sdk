package com.zxhhyj.starmusic.cloud

/** 已登录的云账号。 / A signed-in cloud account. */
data class CloudUser(
    val id: String,
    val email: String? = null,
)

/** 当前会话：账号 + 它所登录的服务器（已归一化成 origin）。 / Current session: account plus the normalized server origin. */
data class CloudSession(
    val serverUrl: String,
    val user: CloudUser,
)

/** 认证失败类型；宿主需要按它映射自己的界面文案。 / Authentication failure kinds for host-side copy mapping. */
enum class CloudAuthErrorCode {
    LOGIN_FAILED,
    REGISTER_FAILED,
    VERIFICATION_FAILED,
    LOGOUT_FAILED,
    MISSING_TOKEN,
    CREDENTIAL_UNAVAILABLE,
    STORAGE_FAILED,
    HTTP,
}

data class CloudAuthError(
    val code: CloudAuthErrorCode,
    val httpStatus: Int? = null,
    val serverMessage: String? = null,
)

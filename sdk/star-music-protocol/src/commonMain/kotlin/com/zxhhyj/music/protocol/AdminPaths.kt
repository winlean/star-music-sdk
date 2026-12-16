package com.zxhhyj.music.protocol

/**
 * 管理后台 API 路径。
 *
 * 与用户端 [StarMusicApiPaths] 分开命名空间：管理端挂在 `/api/admin` 前缀下，与用户端 `/api/v1`
 * 是两个入口，中间没有共享的鉴权中间件——管理令牌带 `admin:` subject 前缀，
 * 用户令牌的 subject 是裸 userId，两边互不买账。
 */
public object AdminApiPaths {
    public const val BASE: String = "/api/admin"
    public const val LOGIN: String = "$BASE/login"
    public const val LOGOUT: String = "$BASE/logout"
    public const val ME: String = "$BASE/me"
    public const val ME_PASSWORD: String = "$ME/password"
    public const val ME_TOTP_SETUP: String = "$ME/totp/setup"
    public const val ME_TOTP_ENABLE: String = "$ME/totp/enable"
    public const val ME_TOTP_DISABLE: String = "$ME/totp/disable"

    public const val ADMINS: String = "$BASE/admins"
    public const val ADMIN_PATTERN: String = "$ADMINS/{id}"
    public const val ADMIN_PASSWORD_PATTERN: String = "$ADMIN_PATTERN/password"

    public const val USERS: String = "$BASE/users"
    public const val USER_PATTERN: String = "$USERS/{id}"
    public const val USER_STATUS_PATTERN: String = "$USER_PATTERN/status"
    public const val USER_SUBSCRIPTION_PATTERN: String = "$USER_PATTERN/subscription"
    public const val USER_SUBSCRIPTION_HISTORY_PATTERN: String = "$USER_PATTERN/subscriptions"
    public const val USER_QUOTA_PATTERN: String = "$USER_PATTERN/quota"
    public const val USER_USAGE_PATTERN: String = "$USER_PATTERN/usage"
    public const val USER_SESSIONS_PATTERN: String = "$USER_PATTERN/sessions"
    public const val USER_SESSION_PATTERN: String = "$USER_SESSIONS_PATTERN/{sessionId}"
    public const val USER_SESSIONS_REVOKE_PATTERN: String = "$USER_PATTERN/sessions/revoke"
    public const val USER_DEVICES_PATTERN: String = "$USER_PATTERN/devices"
    public const val USER_TRACKS_PATTERN: String = "$USER_PATTERN/tracks"
    public const val USER_RESET_CODE_PATTERN: String = "$USER_PATTERN/reset-code"
    public const val USERS_EXPORT: String = "$USERS/export"

    public const val PLANS: String = "$BASE/plans"
    public const val PLAN_PATTERN: String = "$PLANS/{code}"

    public const val AUDIT: String = "$BASE/audit"
    public const val AUDIT_EXPORT: String = "$AUDIT/export"

    public const val OVERVIEW: String = "$BASE/overview"
    public const val OPS: String = "$BASE/ops"
    public const val OPS_RUN: String = "$OPS/run"
    public const val OPS_RUNS: String = "$OPS/runs"
    public const val OPS_ORPHANS: String = "$OPS/orphans"
    public const val OPS_UPLOADS: String = "$OPS/uploads"
    public const val NODES: String = "$BASE/nodes"

    public const val TRACKS: String = "$BASE/tracks"
    public const val TRACK_PATTERN: String = "$TRACKS/{id}"
    public const val TRACK_RESTORE_PATTERN: String = "$TRACK_PATTERN/restore"
    public const val PLAYLISTS: String = "$BASE/playlists"
    public const val PLAYS: String = "$BASE/plays"

    public const val ANNOUNCEMENTS: String = "$BASE/announcements"
    public const val ANNOUNCEMENT_PATTERN: String = "$ANNOUNCEMENTS/{id}"
    public const val EMAIL_TEMPLATES: String = "$BASE/email-templates"
    public const val EMAIL_TEMPLATE_PATTERN: String = "$EMAIL_TEMPLATES/{code}"

    /** 客户端请求用的具体路径。 */
    public fun user(id: String): String = "$USERS/$id"

    public fun userStatus(id: String): String = "$USERS/$id/status"

    public fun userSubscription(id: String): String = "$USERS/$id/subscription"

    public fun userSubscriptionHistory(id: String): String = "$USERS/$id/subscriptions"

    public fun userQuota(id: String): String = "$USERS/$id/quota"

    public fun userUsage(id: String): String = "$USERS/$id/usage"

    public fun userSessions(id: String): String = "$USERS/$id/sessions"

    public fun userSession(id: String, sessionId: String): String = "$USERS/$id/sessions/$sessionId"

    public fun userSessionsRevoke(id: String): String = "$USERS/$id/sessions/revoke"

    public fun userDevices(id: String): String = "$USERS/$id/devices"

    public fun userTracks(id: String): String = "$USERS/$id/tracks"

    public fun userResetCode(id: String): String = "$USERS/$id/reset-code"

    public fun plan(code: String): String = "$PLANS/$code"

    public fun adminAccount(id: String): String = "$ADMINS/$id"

    public fun adminAccountPassword(id: String): String = "$ADMINS/$id/password"

    public fun track(id: String): String = "$TRACKS/$id"

    public fun trackRestore(id: String): String = "$TRACKS/$id/restore"

    public fun announcement(id: String): String = "$ANNOUNCEMENTS/$id"

    public fun emailTemplate(code: String): String = "$EMAIL_TEMPLATES/$code"
}

/** 管理端运维任务类型。 */
public object AdminOpsKinds {
    public const val PURGE_UPLOADS: String = "purge-uploads"
    public const val PURGE_TRACKS: String = "purge-tracks"
    public const val PURGE_GC: String = "purge-gc"
    public const val RECONCILE: String = "reconcile"

    public val ALL: List<String> = listOf(PURGE_UPLOADS, PURGE_TRACKS, PURGE_GC, RECONCILE)
}

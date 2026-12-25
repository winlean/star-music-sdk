package com.zxhhyj.music.protocol.admin

import kotlinx.serialization.Serializable

/**
 * 管理后台的线上类型。
 *
 * 与用户端 DTO 分开放：管理端的字段是"运营视角"的（配额、订阅、审计），
 * 和客户端播放页需要的东西几乎不重叠，混在一起只会让两边都被对方的需求牵着走。
 */

// ---------------------------------------------------------------- 登录 / 管理员

@Serializable
public data class AdminLoginRequest(
    val email: String,
    val password: String,
    val totpCode: String? = null,
)

@Serializable
public data class AdminLoginResponse(
    val adminId: String,
    val email: String,
    val accessToken: String,
    val expiresAt: Long,
    val role: String = "admin",
    val totpEnabled: Boolean = false,
)

@Serializable
public data class AdminMeResponse(
    val adminId: String,
    val email: String,
    val role: String,
    val totpEnabled: Boolean,
    val disabled: Boolean = false,
)

@Serializable
public data class AdminChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
)

@Serializable
public data class AdminTotpSetupResponse(
    val secret: String,
    val otpauthUri: String,
)

@Serializable
public data class AdminTotpEnableRequest(
    val secret: String,
    val code: String,
)

@Serializable
public data class AdminTotpDisableRequest(
    val password: String,
)

@Serializable
public data class AdminAccountDto(
    val id: String,
    val email: String,
    val role: String,
    val disabled: Boolean,
    val totpEnabled: Boolean,
    val createdAt: Long,
)

@Serializable
public data class AdminAccountListResponse(
    val admins: List<AdminAccountDto>,
)

@Serializable
public data class AdminCreateAccountRequest(
    val email: String,
    val password: String,
    val role: String = "admin",
)

@Serializable
public data class AdminUpdateAccountRequest(
    val role: String? = null,
    val disabled: Boolean? = null,
)

@Serializable
public data class AdminResetPasswordRequest(
    val password: String,
)

// ---------------------------------------------------------------- 用户

@Serializable
public data class AdminUserDto(
    val id: String,
    val email: String,
    val status: String,
    val quotaBytes: Long,
    val usedBytes: Long,
    val pendingBytes: Long,
    val createdAt: Long,
    /** 已按"过期即免费"归一化后的套餐。 */
    val plan: String,
    val planStartedAt: Long? = null,
    val planExpiresAt: Long? = null,
    val planSource: String? = null,
)

@Serializable
public data class AdminUserListResponse(
    val users: List<AdminUserDto>,
    val nextCursor: String? = null,
    val total: Int,
)

@Serializable
public data class AdminUsageDayDto(
    val day: String,
    val bytesOut: Long,
    val bytesIn: Long,
)

@Serializable
public data class AdminUsageResponse(
    val days: List<AdminUsageDayDto>,
    val totalBytesOut: Long,
    val totalBytesIn: Long,
)

@Serializable
public data class AdminGrantPlanRequest(
    val plan: String,
    /** 开通/续期天数。重复提交同一天数会累加，不会覆盖。 */
    val days: Int,
)

@Serializable
public data class AdminSetQuotaRequest(
    val quotaBytes: Long,
)

@Serializable
public data class AdminUserStatusRequest(
    /** active 或 disabled。 */
    val status: String,
)

@Serializable
public data class AdminUserSessionDto(
    val id: String,
    val deviceId: String,
    val userAgent: String? = null,
    val expiresAt: Long,
    val lastSeenAt: Long,
    val createdAt: Long,
    val revokedAt: Long? = null,
    val active: Boolean,
)

@Serializable
public data class AdminUserSessionsResponse(
    val sessions: List<AdminUserSessionDto>,
)

@Serializable
public data class AdminUserDeviceDto(
    val id: String,
    val name: String? = null,
    val lastSeen: Long,
    val createdAt: Long,
)

@Serializable
public data class AdminUserDevicesResponse(
    val devices: List<AdminUserDeviceDto>,
)

@Serializable
public data class AdminRevokeSessionsResponse(
    val revoked: Int,
)

@Serializable
public data class AdminSubscriptionEventDto(
    val id: Long,
    val userId: String,
    val action: String,
    val plan: String? = null,
    val days: Int? = null,
    val startedAt: Long? = null,
    val expiresAt: Long? = null,
    val source: String? = null,
    val adminId: String? = null,
    val detail: String? = null,
    val createdAt: Long,
)

@Serializable
public data class AdminSubscriptionHistoryResponse(
    val events: List<AdminSubscriptionEventDto>,
)

// ---------------------------------------------------------------- 套餐

@Serializable
public data class AdminPlanDto(
    val code: String,
    val name: String,
    val priceCents: Int,
    val quotaBytes: Long,
    val trafficBytes: Long,
    val maxDevices: Int,
    val allowStream: Boolean,
    val maxBitrate: Int,
    val allowDownload: Boolean,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val durationDays: Int = 30,
    val huaweiProductId: String? = null,
    val huaweiProductType: String = "non_renewable",
)

@Serializable
public data class AdminPlanListResponse(
    val plans: List<AdminPlanDto>,
    /** 设备数限制当前是否强制。false 表示只在后台展示，不拦登录。 */
    val deviceLimitEnforced: Boolean,
    /** 全站已占用字节（所有用户的 used + pending）。 */
    val storageUsedBytes: Long = 0,
    /** 对象存储的总容量；桶只有固定额度时，这个数比单个用户的配额更关键。 */
    val storageCapacityBytes: Long = 0,
)

/**
 * 编辑套餐。[code] 不可改——它是主键，且被 `t_subscription.plan` 外键引用，
 * 改 code 等于把所有订阅指向一个不存在的套餐。
 */
@Serializable
public data class AdminUpdatePlanRequest(
    val name: String,
    val priceCents: Int,
    val quotaBytes: Long,
    val trafficBytes: Long,
    val maxDevices: Int,
    val allowStream: Boolean,
    val maxBitrate: Int,
    val allowDownload: Boolean,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val durationDays: Int = 30,
    val huaweiProductId: String? = null,
    val huaweiProductType: String = "non_renewable",
)

@Serializable
public data class AdminCreatePlanRequest(
    val code: String,
    val name: String,
    val priceCents: Int,
    val quotaBytes: Long,
    val trafficBytes: Long,
    val maxDevices: Int,
    val allowStream: Boolean,
    val maxBitrate: Int,
    val allowDownload: Boolean,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val durationDays: Int = 30,
    val huaweiProductId: String? = null,
    val huaweiProductType: String = "non_renewable",
)

// ---------------------------------------------------------------- 审计

@Serializable
public data class AdminAuditDto(
    val id: Long,
    val adminId: String,
    val action: String,
    val target: String? = null,
    val detail: String? = null,
    val createdAt: Long,
)

@Serializable
public data class AdminAuditListResponse(
    val entries: List<AdminAuditDto>,
    val total: Int = 0,
)

// ---------------------------------------------------------------- 运维观测

@Serializable
public data class AdminOverviewDto(
    val usersTotal: Int,
    val usersActive: Int,
    val usersDisabled: Int,
    val tracksTotal: Int,
    val tracksDeleted: Int,
    val storageUsedBytes: Long,
    val storageCapacityBytes: Long,
    val trafficTodayBytesOut: Long,
    val trafficTodayBytesIn: Long,
    val traffic30dBytesOut: Long,
    val traffic30dBytesIn: Long,
    val uploadsPending: Int,
    val gcPending: Int,
    val nodesTotal: Int,
    val nodesOnline: Int,
    val subscriptionsActive: Int,
    val subscriptionsExpiringSoon: Int,
    val playsToday: Int,
    val playlistsTotal: Int,
    val paidOrdersTotal: Int = 0,
    val ordersTotal: Int = 0,
)

@Serializable
public data class AdminOpsRunDto(
    val id: Long,
    val kind: String,
    val status: String,
    val summary: String? = null,
    val triggeredBy: String? = null,
    val startedAt: Long,
    val finishedAt: Long? = null,
)

@Serializable
public data class AdminOpsRunsResponse(
    val runs: List<AdminOpsRunDto>,
)

@Serializable
public data class AdminOpsRunRequest(
    val kind: String,
)

@Serializable
public data class AdminMediaNodeDto(
    val id: String,
    val origin: String,
    val capacityBytesPerSecond: Long,
    val leaseUntil: Long,
    val activeUploads: Int,
    val activeStreams: Int,
    val uploadBytesPerSecond: Long,
    val downloadBytesPerSecond: Long,
    val reservedUploads: Int,
    val reservedStreams: Int,
    val online: Boolean,
)

@Serializable
public data class AdminMediaNodesResponse(
    val nodes: List<AdminMediaNodeDto>,
)

@Serializable
public data class AdminOrphanObjectDto(
    val objectKey: String,
    val userId: String,
    val reason: String,
    val attempts: Int,
    val createdAt: Long,
)

@Serializable
public data class AdminOrphanObjectsResponse(
    val objects: List<AdminOrphanObjectDto>,
)

@Serializable
public data class AdminPendingUploadDto(
    val id: String,
    val userId: String,
    val objectKey: String,
    val coverKey: String? = null,
    val sizeBytes: Long,
    val status: String,
    val expiresAt: Long,
    val createdAt: Long,
)

@Serializable
public data class AdminPendingUploadsResponse(
    val uploads: List<AdminPendingUploadDto>,
)

// ---------------------------------------------------------------- 内容

@Serializable
public data class AdminTrackDto(
    val id: String,
    val userId: String,
    val userEmail: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Int? = null,
    val sizeBytes: Long,
    val mime: String,
    val createdAt: Long,
    val deletedAt: Long? = null,
    val coverKey: String? = null,
)

@Serializable
public data class AdminTrackListResponse(
    val tracks: List<AdminTrackDto>,
    val total: Int = 0,
)

@Serializable
public data class AdminPlaylistDto(
    val id: String,
    val userId: String,
    val userEmail: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val trackCount: Int,
)

@Serializable
public data class AdminPlaylistListResponse(
    val playlists: List<AdminPlaylistDto>,
    val total: Int = 0,
)

@Serializable
public data class AdminPlayEventDto(
    val id: String,
    val userId: String,
    val userEmail: String,
    val trackId: String,
    val trackTitle: String? = null,
    val playedAt: Long,
    val positionMs: Int,
    val completed: Boolean,
)

@Serializable
public data class AdminPlayEventListResponse(
    val events: List<AdminPlayEventDto>,
    val total: Int = 0,
)

// ---------------------------------------------------------------- 公告 / 邮件模板

@Serializable
public data class AdminAnnouncementDto(
    val id: String,
    val title: String,
    val content: String,
    val active: Boolean,
    val publishedAt: Long? = null,
    val expiresAt: Long? = null,
    val createdBy: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
public data class AdminAnnouncementListResponse(
    val announcements: List<AdminAnnouncementDto>,
)

@Serializable
public data class AdminSaveAnnouncementRequest(
    val title: String,
    val content: String,
    val active: Boolean = true,
    val publishedAt: Long? = null,
    val expiresAt: Long? = null,
)

@Serializable
public data class AnnouncementDto(
    val id: String,
    val title: String,
    val content: String,
    val publishedAt: Long? = null,
    val expiresAt: Long? = null,
)

@Serializable
public data class AnnouncementListResponse(
    val announcements: List<AnnouncementDto>,
)

@Serializable
public data class AdminEmailTemplateDto(
    val code: String,
    val subject: String,
    val textBody: String,
    val htmlBody: String,
    val updatedAt: Long,
)

@Serializable
public data class AdminEmailTemplateListResponse(
    val templates: List<AdminEmailTemplateDto>,
)

@Serializable
public data class AdminUpdateEmailTemplateRequest(
    val subject: String,
    val textBody: String,
    val htmlBody: String,
)

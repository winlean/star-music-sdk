package com.zxhhyj.music.protocol.music

import kotlinx.serialization.Serializable

@Serializable
data class TrackDto(
    val id: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Int? = null,
    val sizeBytes: Long,
    val mime: String,
    val createdAt: Long,
    val coverUrl: String? = null,
)

@Serializable
data class TrackListResponse(val tracks: List<TrackDto>, val nextCursor: String? = null)

/** 每日下行/上行字节。 / Daily traffic counters. */
@Serializable
data class UsageDto(val day: String, val bytesOut: Long, val bytesIn: Long)

/** 用量区间响应；服务端按天返回。 / Usage range response, one row per day. */
@Serializable
data class UsageResponse(val days: List<UsageDto>)

@Serializable
data class QuotaDto(
    val quotaBytes: Long,
    val usedBytes: Long,
    val pendingBytes: Long,
    val remainingBytes: Long,
)

@Serializable
data class UploadGrantRequest(val sizeBytes: Long)

@Serializable
data class UploadGrantResponse(val url: String, val ticket: String, val expiresAt: Long)

@Serializable
data class PlaybackResponse(
    val url: String,
    /** 服务端签发的取流/下载票据真实过期时间（毫秒时间戳）；旧服务端可能不返回。 */
    val expiresAtEpochMs: Long? = null,
)

/** 歌单。列表里只带曲目数量，详情里才带曲目列表。 */
@Serializable
data class PlaylistDto(
    val id: String,
    val name: String,
    val trackCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val tracks: List<TrackDto>? = null,
)

@Serializable
data class PlaylistsResponse(val playlists: List<PlaylistDto>)

@Serializable
data class PlaylistCreateRequest(val name: String, val trackIds: List<String> = emptyList())

@Serializable
data class PlaylistRenameRequest(val name: String)

@Serializable
data class PlaylistTracksRequest(val trackIds: List<String>)

/** 播放上报：positionMs 是上报时的进度，completed 表示是否播完。 */
@Serializable
data class PlayReportRequest(
    val trackId: String,
    val positionMs: Int = 0,
    val completed: Boolean = false,
)

@Serializable
data class PlayEventDto(
    val trackId: String,
    val playedAt: Long,
    val positionMs: Int,
    val completed: Boolean,
)

@Serializable
data class PlayHistoryResponse(val plays: List<PlayEventDto>)

/** 歌词：text 为 LRC 或纯文本，format 让客户端知道要不要解析时间轴。 */
@Serializable
data class LyricsDto(val trackId: String, val text: String?, val format: String? = null)

@Serializable
data class LyricsUpdateRequest(val text: String?)

@Serializable
data class SearchResponse(val tracks: List<TrackDto>)

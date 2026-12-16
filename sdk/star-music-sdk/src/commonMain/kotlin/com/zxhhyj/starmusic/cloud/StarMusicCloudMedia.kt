package com.zxhhyj.starmusic.cloud

import com.zxhhyj.music.protocol.StarMusicApiPaths
import com.zxhhyj.music.protocol.StarMusicMediaUrls
import com.zxhhyj.music.protocol.music.LyricsDto
import com.zxhhyj.music.protocol.music.PlaybackResponse
import com.zxhhyj.music.protocol.music.QuotaDto
import com.zxhhyj.music.protocol.music.SearchResponse
import com.zxhhyj.music.protocol.music.TrackDto
import com.zxhhyj.music.protocol.music.TrackListResponse
import com.zxhhyj.music.protocol.music.UsageResponse
import kotlinx.serialization.json.Json

/**
 * 云曲库的媒体接口：曲目分页、播放地址、空间配额、上传。
 *
 * 所有请求都经会话引擎发出，因此令牌刷新、账号切换与 401 处理与认证共用一个状态机。
 * Media endpoints of the cloud library: track pages, playback URLs, quota and upload. Every call
 * goes through the session engine, so token refresh, account switches and 401 handling share one
 * state machine with authentication.
 */
internal class StarMusicCloudMedia(private val auth: StarMusicCloudAuth) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun tracks(cursor: String?): TrackListResponse = read(
        "GET",
        StarMusicApiPaths.TRACKS + (cursor?.let { "?cursor=${encodeComponent(it)}" } ?: ""),
    )

    suspend fun play(trackId: String): PlaybackResponse {
        val server = auth.sessionServerUrl ?: throw CloudHttpException(401)
        val playback = read<PlaybackResponse>("GET", StarMusicApiPaths.play(trackId, direct = true))
        // 换账号后旧响应必须作废，否则会把别人的取流地址缓存下来。 / Discard responses that belong to a previous account.
        if (auth.sessionServerUrl != server) throw CloudHttpException(401)
        require(StarMusicMediaUrls.isStreamUrl(server, playback.url))
        return playback
    }

    /** 原文件下载地址：走下载授权（不是播放票据）。 */
    suspend fun download(trackId: String): PlaybackResponse {
        val server = auth.sessionServerUrl ?: throw CloudHttpException(401)
        val playback = read<PlaybackResponse>("GET", StarMusicApiPaths.download(trackId, direct = true))
        // 换账号后旧响应必须作废。 / Discard responses that belong to a previous account.
        if (auth.sessionServerUrl != server) throw CloudHttpException(401)
        require(StarMusicMediaUrls.isStreamUrl(server, playback.url))
        return playback
    }

    /**
     * 软删除云端曲目。
     *
     * 404 视为「已经删了」：界面上重复点击删除不该报错。其它非 2xx 原样抛给调用方分类。
     */
    suspend fun delete(trackId: String) {
        val server = auth.sessionServerUrl ?: throw CloudHttpException(401)
        val response = auth.request("DELETE", StarMusicApiPaths.track(trackId))
        if (auth.sessionServerUrl != server) throw CloudHttpException(401)
        if (response.status !in 200..299 && response.status != 404) {
            throw CloudHttpException(response.status, response.body)
        }
    }

    suspend fun quota(): QuotaDto = read("GET", StarMusicApiPaths.QUOTA)

    /** 本月/指定区间的每日用量；参数为空时由服务端按当前月份处理。 */
    suspend fun usage(from: String? = null, to: String? = null): UsageResponse {
        val query = listOfNotNull(
            from?.let { "from=${encodeComponent(it)}" },
            to?.let { "to=${encodeComponent(it)}" },
        ).joinToString("&")
        return read("GET", StarMusicApiPaths.USAGE + if (query.isEmpty()) "" else "?$query")
    }

    suspend fun search(query: String): SearchResponse {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SearchResponse(emptyList())
        return read("GET", StarMusicApiPaths.search(keyword))
    }

    /** 歌词原文；服务端没有歌词时返回 null 而不是失败。 / Raw lyrics, null when the server has none. */
    suspend fun lyrics(trackId: String): String? = read<LyricsDto>("GET", StarMusicApiPaths.lyrics(trackId)).text

    suspend fun upload(
        sizeBytes: Long,
        send: suspend (url: String, authorization: String) -> CloudHttpResponse,
    ): TrackDto {
        val server = auth.sessionServerUrl ?: throw CloudHttpException(401)
        val generation = auth.generation
        return decode(auth.uploadRequest(server, generation, sizeBytes, send))
    }

    private suspend inline fun <reified T> read(method: String, path: String, body: String? = null): T =
        decode(auth.request(method, path, body))

    private inline fun <reified T> decode(response: CloudHttpResponse): T {
        if (response.status !in 200..299) throw CloudHttpException(response.status, response.body)
        return json.decodeFromString(response.body)
    }
}

/** RFC 3986 编码，用于游标与路径段。 / RFC 3986 encoding for cursors and path segments. */
internal fun encodeComponent(value: String): String = buildString {
    val hex = "0123456789ABCDEF"
    for (byte in value.encodeToByteArray()) {
        val code = byte.toInt() and 0xff
        if (code in 'a'.code..'z'.code || code in 'A'.code..'Z'.code || code in '0'.code..'9'.code ||
            code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
        ) {
            append(code.toChar())
        } else {
            append('%')
            append(hex[code shr 4])
            append(hex[code and 0xf])
        }
    }
}

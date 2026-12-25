package com.zxhhyj.music.protocol

/**
 * Star Music 后端 API 路径。
 *
 * 客户端与服务端都从这里取路径，避免同一串字面量在两边各写一遍后漂移。
 * Star Music backend API paths. Both ends read them from here so the literals cannot drift apart.
 */
object StarMusicApiPaths {
    const val AUTH_CODE = "/api/v1/auth/code"
    const val AUTH_REGISTER = "/api/v1/auth/register"
    const val AUTH_LOGIN = "/api/v1/auth/login"
    const val AUTH_REFRESH = "/api/v1/auth/refresh"
    const val AUTH_LOGOUT = "/api/v1/auth/logout"
    const val AUTH_RESET = "/api/v1/auth/reset"
    const val QUOTA = "/api/v1/me/quota"
    const val TRACKS = "/api/v1/tracks"
    const val UPLOADS = "/api/v1/uploads"
    const val STREAM = "/api/v1/stream"
    const val MEDIA_UPLOAD_GRANTS = "/api/v1/media/upload-grants"
    const val MEDIA_UPLOAD = "/api/v1/media/upload"
    const val PLAYLISTS = "/api/v1/playlists"
    const val PLAYS = "/api/v1/plays"
    const val SEARCH = "/api/v1/search"
    const val USAGE = "/api/v1/me/usage"
    const val PLANS = "/api/v1/plans"
    const val SUBSCRIPTION = "/api/v1/subscription"
    const val SUBSCRIPTION_RESTORE_HUAWEI_IAP = "/api/v1/subscription/restore/huawei-iap"
    const val ORDERS = "/api/v1/orders"
    const val HUAWEI_IAP_WEBHOOK = "/api/v1/webhooks/huawei-iap"
    const val ANNOUNCEMENTS = "/api/v1/announcements"

    fun order(id: String): String = "$ORDERS/${encodePathSegment(id)}"

    fun orderVerifyHuaweiIap(id: String): String = "${order(id)}/verify/huawei-iap"

    fun track(id: String): String = "$TRACKS/${encodePathSegment(id)}"

    fun play(id: String, direct: Boolean = false): String = "${track(id)}/play" + if (direct) "?delivery=direct" else ""

    fun download(id: String, direct: Boolean = false): String = "${track(id)}/download" + if (direct) "?delivery=direct" else ""

    fun lyrics(id: String): String = "${track(id)}/lyrics"

    fun playlist(id: String): String = "$PLAYLISTS/${encodePathSegment(id)}"

    fun playlistTracks(id: String): String = "${playlist(id)}/tracks"

    fun playlistTrack(id: String, trackId: String): String = "${playlistTracks(id)}/${encodePathSegment(trackId)}"

    fun search(query: String, limit: Int? = null): String {
        val encoded = query.encodeToByteArray().joinToString("") { byte ->
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") char.toString()
            else "%" + "0123456789ABCDEF"[code shr 4] + "0123456789ABCDEF"[code and 0x0f]
        }
        return "$SEARCH?q=$encoded" + (limit?.let { "&limit=$it" } ?: "")
    }

    private fun encodePathSegment(value: String): String = buildString {
        require(value.isNotEmpty() && value != "." && value != "..")
        val hex = "0123456789ABCDEF"
        value.encodeToByteArray().forEach { byte ->
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") {
                append(char)
            } else {
                append('%')
                append(hex[code shr 4])
                append(hex[code and 0x0f])
            }
        }
    }
}

object StarMusicMediaUrls {
    fun isUploadUrl(serverOrigin: String, url: String): Boolean =
        isEndpoint(serverOrigin, url, StarMusicApiPaths.MEDIA_UPLOAD)

    fun isUploadTicket(ticket: String): Boolean = uploadTicket.matches(ticket)

    fun isStreamUrl(serverOrigin: String, url: String): Boolean {
        val endpoint = url.substringBefore("?ticket=", missingDelimiterValue = "")
        val ticket = url.substringAfter("?ticket=", missingDelimiterValue = "")
        return streamTicket.matches(ticket) && isEndpoint(serverOrigin, endpoint, StarMusicApiPaths.STREAM)
    }

    private fun isEndpoint(serverOrigin: String, url: String, path: String): Boolean {
        if (!url.endsWith(path)) return false
        val origin = url.removeSuffix(path)
        if (origin == serverOrigin) return httpsRoot.matches(serverOrigin) || loopbackRoot.matches(serverOrigin)
        val host = publicRoot.matchEntire(serverOrigin)?.groupValues?.get(1) ?: return false
        val prefix = "https://media-"
        val suffix = ".$host"
        if (!origin.startsWith(prefix) || !origin.endsWith(suffix)) return false
        val id = origin.removePrefix(prefix).removeSuffix(suffix)
        return nodeId.matches(id) && ("media-$id.$host").length <= 253
    }

    private const val label = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
    private val httpsRoot = Regex("https://(?:\\[[0-9a-f:.]+\\]|[a-z0-9.-]+)(?::[0-9]{1,5})?")
    private val loopbackRoot = Regex("http://(?:localhost|127\\.0\\.0\\.1|\\[::1\\])(?::[0-9]{1,5})?")
    private val publicRoot = Regex("https://((?:$label\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?)(?::[0-9]{1,5})?")
    private val nodeId = Regex("[a-z0-9](?:[a-z0-9-]{0,55}[a-z0-9])?")
    private val uploadTicket = Regex("[A-Za-z0-9_-]{43}")
    private val streamTicket = Regex("[A-Za-z0-9_.-]+")
}

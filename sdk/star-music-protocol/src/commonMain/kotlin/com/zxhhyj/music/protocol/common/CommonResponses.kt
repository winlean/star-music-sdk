package com.zxhhyj.music.protocol.common

import kotlinx.serialization.Serializable

/**
 * 通用错误响应。服务端保证 `message` 非空，客户端只把它当原始数据处理。
 * Generic error response. The server always sends a non-null message; clients treat it as raw data.
 */
@Serializable
data class ErrorResponse(val message: String)

/** 通用成功响应。 / Generic success response. */
@Serializable
data class OkResponse(val ok: Boolean = true)

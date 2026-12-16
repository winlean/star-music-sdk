package com.zxhhyj.music.protocol.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StarMusicCodeRequest(val email: String, val purpose: String = "register")

@Serializable
data class StarMusicRegisterRequest(
    val email: String,
    val code: String,
    val password: String,
    val deviceId: String,
)

@Serializable
data class StarMusicLoginRequest(val email: String, val password: String, val deviceId: String)

@Serializable
data class StarMusicRefreshRequest(val refreshToken: String)

@Serializable
data class StarMusicLogoutRequest(val refreshToken: String)

/** 忘记密码：邮箱 + 重置验证码 + 新密码。成功后服务端吊销该账号全部会话。 */
@Serializable
data class StarMusicResetPasswordRequest(
    val email: String,
    val code: String,
    val password: String,
)

@Serializable
data class StarMusicAuthResponse(
    val userId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
)

@Serializable
data class StarMusicErrorResponse(val error: String)

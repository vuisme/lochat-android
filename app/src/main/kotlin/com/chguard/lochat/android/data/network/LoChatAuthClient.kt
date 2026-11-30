package com.chguard.lochat.android.data.network

import com.chguard.lochat.android.data.model.AuthFlowState
import com.chguard.lochat.android.data.model.LoginFlowStep
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.model.UserSession
import com.chguard.lochat.android.data.model.WellKnownConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class LoChatAuthException(
    val errcode: String?,
    override val message: String,
) : Exception(message)

class LoChatAuthClient(
    private val httpClient: OkHttpClient,
    private val platformController: PlatformSessionController = PlatformSessionController(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun discoverWorkspace(workspaceInput: String): WellKnownConfig = withContext(Dispatchers.IO) {
        val cleaned = workspaceInput.trim().removeSuffix("/").let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
        }
        val defaultConfig = if (cleaned.contains("lochat.com", ignoreCase = true)) {
            WellKnownConfig()
        } else {
            val host = runCatching { java.net.URI(cleaned).host ?: cleaned }.getOrDefault("lochat.com")
            WellKnownConfig(
                homeserverBaseUrl = cleaned,
                serverName = host,
                authBaseUrl = "https://auth.$host",
                taskBaseUrl = "https://task.$host"
            )
        }

        val req = Request.Builder()
            .url("$cleaned/.well-known/matrix/client")
            .get()
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext defaultConfig
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                val hsUrl = obj["m.homeserver"]?.jsonObject?.get("base_url")?.jsonPrimitive?.content
                    ?.trim()?.removeSuffix("/") ?: defaultConfig.homeserverBaseUrl
                val authUrl = obj["auth_server"]?.jsonObject?.get("base_url")?.jsonPrimitive?.content
                    ?.trim()?.removeSuffix("/") ?: defaultConfig.authBaseUrl
                val taskUrl = obj["task_server"]?.jsonObject?.get("base_url")?.jsonPrimitive?.content
                    ?.trim()?.removeSuffix("/") ?: defaultConfig.taskBaseUrl
                WellKnownConfig(
                    homeserverBaseUrl = hsUrl,
                    serverName = defaultConfig.serverName,
                    authBaseUrl = authUrl,
                    taskBaseUrl = taskUrl
                )
            }
        }.getOrDefault(defaultConfig)
    }

    suspend fun startEmailLogin(
        email: String,
        config: WellKnownConfig,
    ): AuthFlowState {
        val payload = buildJsonObject {
            put("step", JsonPrimitive(LoginFlowStep.LOGIN.wireName))
            put("email", JsonPrimitive(email.trim()))
        }
        return postLoginStep(payload, config, previous = null)
    }

    suspend fun startPhoneLogin(
        countryIso2: String,
        phoneNumber: String,
        config: WellKnownConfig,
    ): AuthFlowState {
        val payload = buildJsonObject {
            put("step", JsonPrimitive(LoginFlowStep.LOGIN.wireName))
            put("country", JsonPrimitive(countryIso2.trim().uppercase()))
            put("phone", JsonPrimitive(phoneNumber.trim()))
        }
        return postLoginStep(payload, config, previous = null)
    }

    suspend fun submitStepValue(
        step: LoginFlowStep,
        value: String,
        currentState: AuthFlowState,
    ): AuthFlowState {
        val payload = buildJsonObject {
            put("step", JsonPrimitive(step.wireName))
            put("value", JsonPrimitive(value))
            put("sessionTemp", JsonPrimitive(currentState.sessionTemp))
            if (step == LoginFlowStep.VERIFY_OTP || step == LoginFlowStep.VERIFY_RESET_KEYS) {
                if (currentState.userId.isNotBlank()) {
                    put("userId", JsonPrimitive(currentState.userId))
                }
            }
        }
        val config = WellKnownConfig(
            homeserverBaseUrl = currentState.homeserverUrl,
            authBaseUrl = currentState.authUrl,
        )
        return postLoginStep(payload, config, previous = currentState)
    }

    suspend fun requestOtpForFlow(
        step: LoginFlowStep,
        currentState: AuthFlowState,
    ): AuthFlowState {
        val payload = buildJsonObject {
            put("step", JsonPrimitive(step.wireName))
            if (currentState.userId.isNotBlank()) {
                put("value", JsonPrimitive(currentState.userId))
            }
            put("sessionTemp", JsonPrimitive(currentState.sessionTemp))
        }
        val config = WellKnownConfig(
            homeserverBaseUrl = currentState.homeserverUrl,
            authBaseUrl = currentState.authUrl,
        )
        return postLoginStep(payload, config, previous = currentState)
    }

    private suspend fun postLoginStep(
        payload: JsonObject,
        config: WellKnownConfig,
        previous: AuthFlowState?,
    ): AuthFlowState = withContext(Dispatchers.IO) {
        val candidates = if (previous != null && platformController.selectedMode == PlatformProfile.AUTO) {
            listOf(previous.resolvedPlatform) +
                PlatformProfile.concreteProfiles().filter { it != previous.resolvedPlatform }
        } else {
            platformController.candidateProfilesForAuth()
        }

        val triedPlatforms = mutableListOf<PlatformProfile>()
        var lastPlatformErr: LoChatAuthException? = null

        for (candidate in candidates) {
            triedPlatforms += candidate
            try {
                val state = executeSingleLoginStep(payload, config, previous, candidate)
                platformController.lockEffectiveProfile(candidate)
                return@withContext state
            } catch (err: LoChatAuthException) {
                if (err.errcode == "M_PLATFORM_NOT_ALLOW") {
                    lastPlatformErr = err
                    continue
                }
                platformController.lockEffectiveProfile(candidate)
                throw err
            }
        }

        val triedNames = triedPlatforms.joinToString(", ") { it.wireId }
        val detailMsg = if (platformController.selectedMode != PlatformProfile.AUTO) {
            "Máy chủ từ chối nền tảng '${platformController.selectedMode.shortLabel}' (M_PLATFORM_NOT_ALLOW). Hãy chuyển chế độ nền tảng sang 'Tự động' trong mục Máy chủ."
        } else {
            "Tài khoản này đã bị quản trị viên khóa toàn bộ nền tảng đăng nhập ($triedNames) — mã lỗi M_PLATFORM_NOT_ALLOW."
        }
        throw LoChatAuthException(
            errcode = lastPlatformErr?.errcode ?: "M_PLATFORM_NOT_ALLOW",
            message = detailMsg,
        )
    }

    private fun executeSingleLoginStep(
        payload: JsonObject,
        config: WellKnownConfig,
        previous: AuthFlowState?,
        candidateProfile: PlatformProfile,
    ): AuthFlowState {
        val url = "${config.authBaseUrl.removeSuffix("/")}/auth/login"
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header(PlatformHeaderInterceptor.HEADER_INTERNAL_PLATFORM_OVERRIDE, candidateProfile.wireId)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            val rootObj = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()

            if (!resp.isSuccessful) {
                val errcode = rootObj?.get("errcode")?.jsonPrimitive?.content
                    ?: rootObj?.get("code")?.jsonPrimitive?.content
                val serverError = rootObj?.get("error")?.jsonPrimitive?.content
                    ?: rootObj?.get("message")?.jsonPrimitive?.content
                throw LoChatAuthException(
                    errcode = errcode,
                    message = mapErrorToVietnamese(errcode, serverError, resp.code)
                )
            }

            val dataObj = (rootObj?.get("data") as? JsonObject) ?: rootObj
                ?: throw LoChatAuthException(null, "Phản hồi từ máy chủ xác thực không hợp lệ.")

            val errcode = dataObj["errcode"]?.jsonPrimitive?.content
            if (!errcode.isNullOrBlank()) {
                val serverError = dataObj["error"]?.jsonPrimitive?.content
                throw LoChatAuthException(errcode, mapErrorToVietnamese(errcode, serverError, resp.code))
            }

            val token = dataObj["token"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: previous?.loginToken
            val rawNextStep = dataObj["nextStep"]?.jsonPrimitive?.content
            val resolvedStep = when {
                !rawNextStep.isNullOrBlank() -> LoginFlowStep.fromWire(rawNextStep)
                !token.isNullOrBlank() -> LoginFlowStep.DONE
                else -> LoginFlowStep.UNKNOWN
            }

            return AuthFlowState(
                nextStep = resolvedStep,
                sessionTemp = dataObj["sessionTemp"]?.jsonPrimitive?.content
                    ?: previous?.sessionTemp.orEmpty(),
                userId = dataObj["userId"]?.jsonPrimitive?.content
                    ?: previous?.userId.orEmpty(),
                displayName = dataObj["displayName"]?.jsonPrimitive?.content
                    ?: previous?.displayName.orEmpty(),
                username = dataObj["username"]?.jsonPrimitive?.content
                    ?: previous?.username.orEmpty(),
                email = dataObj["email"]?.jsonPrimitive?.content
                    ?: previous?.email.orEmpty(),
                address = dataObj["address"]?.jsonPrimitive?.content
                    ?: previous?.address.orEmpty(),
                retryAfterSeconds = dataObj["retryAfter"]?.jsonPrimitive?.intOrNull ?: 60,
                loginToken = token,
                homeserverUrl = config.homeserverBaseUrl,
                authUrl = config.authBaseUrl,
                qrOtpAuthUrl = dataObj["otpAuthUrl"]?.jsonPrimitive?.content
                    ?: dataObj["qrCodeUrl"]?.jsonPrimitive?.content,
                secretKey2Fa = dataObj["secret"]?.jsonPrimitive?.content,
                resolvedPlatform = candidateProfile,
            )
        }
    }

    /**
     * Exchanges the JWT loginToken issued by auth.lochat.com with Matrix Homeserver /_matrix/client/v3/login.
     * LoChat Homeserver expects "org.matrix.login.jwt" (verified from webapp.asar module 56108 / 93787);
     * sending "m.login.token" causes Synapse to reject the JWT with "Invalid login token".
     */
    suspend fun exchangeMatrixLoginToken(
        homeserverUrl: String,
        authUrl: String,
        loginToken: String,
        fallbackDisplayName: String = "",
    ): UserSession = withContext(Dispatchers.IO) {
        try {
            executeMatrixTokenExchange(
                homeserverUrl = homeserverUrl,
                authUrl = authUrl,
                loginToken = loginToken,
                loginType = "org.matrix.login.jwt",
                fallbackDisplayName = fallbackDisplayName,
            )
        } catch (jwtErr: LoChatAuthException) {
            if (jwtErr.errcode == "M_UNKNOWN" || jwtErr.errcode == "M_UNRECOGNIZED") {
                executeMatrixTokenExchange(
                    homeserverUrl = homeserverUrl,
                    authUrl = authUrl,
                    loginToken = loginToken,
                    loginType = "m.login.token",
                    fallbackDisplayName = fallbackDisplayName,
                )
            } else {
                throw jwtErr
            }
        }
    }

    private fun executeMatrixTokenExchange(
        homeserverUrl: String,
        authUrl: String,
        loginToken: String,
        loginType: String,
        fallbackDisplayName: String,
    ): UserSession {
        val activeProfile = platformController.effectiveProfile
        val url = "${homeserverUrl.removeSuffix("/")}/_matrix/client/v3/login"
        val bodyJson = buildJsonObject {
            put("type", JsonPrimitive(loginType))
            put("token", JsonPrimitive(loginToken.trim()))
            put("initial_device_display_name", JsonPrimitive(activeProfile.deviceDisplayName))
        }
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header(PlatformHeaderInterceptor.HEADER_INTERNAL_PLATFORM_OVERRIDE, activeProfile.wireId)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (!resp.isSuccessful || obj == null) {
                val errcode = obj?.get("errcode")?.jsonPrimitive?.content
                val msg = obj?.get("error")?.jsonPrimitive?.content
                throw LoChatAuthException(errcode, mapErrorToVietnamese(errcode, msg, resp.code))
            }
            val userId = obj["user_id"]?.jsonPrimitive?.content
                ?: throw LoChatAuthException(null, "Thiếu user_id từ Matrix homeserver.")
            val accessToken = obj["access_token"]?.jsonPrimitive?.content
                ?: throw LoChatAuthException(null, "Thiếu access_token từ Matrix homeserver.")
            val deviceId = obj["device_id"]?.jsonPrimitive?.content.orEmpty()
            val resolvedHs = obj["well_known"]?.jsonObject
                ?.get("m.homeserver")?.jsonObject
                ?.get("base_url")?.jsonPrimitive?.content
                ?.trim()?.removeSuffix("/") ?: homeserverUrl.removeSuffix("/")

            return UserSession(
                homeserverUrl = resolvedHs,
                authUrl = authUrl,
                userId = userId,
                deviceId = deviceId,
                accessToken = accessToken,
                displayName = fallbackDisplayName,
                platformProfile = activeProfile.wireId,
            )
        }
    }

    /**
     * Standard Matrix password login fallback for standard Matrix homeservers or testing accounts.
     */
    suspend fun loginDirectMatrixPassword(
        homeserverUrl: String,
        authUrl: String,
        usernameOrUserId: String,
        password: String,
    ): UserSession = withContext(Dispatchers.IO) {
        val activeProfile = platformController.effectiveProfile
        val url = "${homeserverUrl.removeSuffix("/")}/_matrix/client/v3/login"
        val bodyJson = buildJsonObject {
            put("type", JsonPrimitive("m.login.password"))
            put(
                "identifier",
                buildJsonObject {
                    put("type", JsonPrimitive("m.id.user"))
                    put("user", JsonPrimitive(usernameOrUserId.trim()))
                }
            )
            put("password", JsonPrimitive(password))
            put("initial_device_display_name", JsonPrimitive(activeProfile.deviceDisplayName))
        }
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header(PlatformHeaderInterceptor.HEADER_INTERNAL_PLATFORM_OVERRIDE, activeProfile.wireId)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (!resp.isSuccessful || obj == null) {
                val errcode = obj?.get("errcode")?.jsonPrimitive?.content
                val msg = obj?.get("error")?.jsonPrimitive?.content
                throw LoChatAuthException(errcode, mapErrorToVietnamese(errcode, msg, resp.code))
            }
            UserSession(
                homeserverUrl = homeserverUrl.removeSuffix("/"),
                authUrl = authUrl,
                userId = obj["user_id"]?.jsonPrimitive?.content
                    ?: throw LoChatAuthException(null, "Thiếu user_id."),
                deviceId = obj["device_id"]?.jsonPrimitive?.content.orEmpty(),
                accessToken = obj["access_token"]?.jsonPrimitive?.content
                    ?: throw LoChatAuthException(null, "Thiếu access_token."),
                platformProfile = activeProfile.wireId,
            )
        }
    }

    /**
     * Validates and restores a session from an existing Matrix access token (e.g., copied from LoChat Desktop).
     */
    suspend fun loginWithAccessToken(
        homeserverUrl: String,
        authUrl: String,
        accessToken: String,
    ): UserSession = withContext(Dispatchers.IO) {
        val activeProfile = platformController.effectiveProfile
        val cleanHs = homeserverUrl.trim().removeSuffix("/")
        val cleanToken = accessToken.trim()
        // If user pasted a JWT login token (header.payload.signature), exchange via org.matrix.login.jwt
        if (cleanToken.startsWith("eyJ") && cleanToken.count { it == '.' } == 2) {
            return@withContext exchangeMatrixLoginToken(
                homeserverUrl = cleanHs,
                authUrl = authUrl,
                loginToken = cleanToken,
            )
        }
        val req = Request.Builder()
            .url("$cleanHs/_matrix/client/v3/account/whoami")
            .header("Authorization", "Bearer $cleanToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            if (!resp.isSuccessful || obj == null) {
                val errcode = obj?.get("errcode")?.jsonPrimitive?.content
                val msg = obj?.get("error")?.jsonPrimitive?.content
                throw LoChatAuthException(errcode, mapErrorToVietnamese(errcode, msg, resp.code))
            }
            val userId = obj["user_id"]?.jsonPrimitive?.content
                ?: throw LoChatAuthException(null, "Token không hợp lệ (không đọc được user_id).")
            val deviceId = obj["device_id"]?.jsonPrimitive?.content.orEmpty()
            UserSession(
                homeserverUrl = cleanHs,
                authUrl = authUrl,
                userId = userId,
                deviceId = deviceId,
                accessToken = cleanToken,
                platformProfile = activeProfile.wireId,
            )
        }
    }

    private fun mapErrorToVietnamese(errcode: String?, serverMessage: String?, statusCode: Int): String {
        return when (errcode) {
            "M_PLATFORM_NOT_ALLOW" ->
                "Máy chủ LoChat từ chối nền tảng này (M_PLATFORM_NOT_ALLOW) theo chính sách quản trị của tài khoản."
            "M_SESSION_NOT_EXISTS_OR_EXPIRED" ->
                "Phiên đăng nhập đã hết hạn. Vui lòng bắt đầu đăng nhập lại."
            "M_USER_DEACTIVATED" ->
                "Tài khoản này đã bị vô hiệu hóa."
            "M_IP_ADDRESS_BLOCKED" ->
                "Địa chỉ IP hiện tại không nằm trong danh sách cho phép của tổ chức (IP Whitelist)."
            "M_OTP_IS_INVALID" ->
                "Mã OTP không chính xác. Vui lòng kiểm tra lại."
            "M_OTP_EXPIRED" ->
                "Mã OTP đã hết hạn. Vui lòng bấm gửi lại mã mới."
            "M_OTP_MAX_ATTEMPTS_EXCEEDED" ->
                "Nhập sai OTP quá số lần quy định. Phiên đăng nhập đã bị hủy."
            "M_OTP_REQUEST_RATE_LIMITED" ->
                "Bạn yêu cầu gửi OTP quá nhanh. Vui lòng đợi ít phút rồi thử lại."
            "M_TWO_FACTOR_IS_INVALID" ->
                "Mã xác thực 2 lớp (Authenticator) không chính xác."
            "M_TWO_FACTOR_MAX_ATTEMPTS_EXCEEDED" ->
                "Nhập sai mã 2FA quá số lần cho phép."
            "M_INVALID_PASSPHRASE_OR_RECOVERY_KEY", "M_INCORRECT_RECOVERY_KEY" ->
                "Khóa khôi phục bảo mật (Recovery Key) không chính xác."
            "M_USER_NOT_FOUND" ->
                "Không tìm thấy tài khoản trên máy chủ LoChat."
            "M_INVALID_PHONE_NUMBER" ->
                "Số điện thoại không đúng định dạng."
            "M_FORBIDDEN" ->
                serverMessage ?: "Thông tin đăng nhập hoặc mật khẩu không chính xác."
            "M_LIMIT_EXCEEDED" ->
                "Quá giới hạn tần suất yêu cầu tới máy chủ. Vui lòng đợi giây lát."
            else -> serverMessage?.takeIf { it.isNotBlank() }
                ?: "Lỗi kết nối máy chủ xác thực (HTTP $statusCode)."
        }
    }
}

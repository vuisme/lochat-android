package com.chguard.lochat.android

import com.chguard.lochat.android.data.model.LoginFlowStep
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.model.WellKnownConfig
import com.chguard.lochat.android.data.network.LoChatAuthClient
import com.chguard.lochat.android.data.network.LoChatAuthException
import com.chguard.lochat.android.data.network.PlatformHeaderInterceptor
import com.chguard.lochat.android.data.network.PlatformSessionController
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformAuthClientTest {

    @Test
    fun interceptor_replacesDefaultOkHttpUserAgentWithDesktopLoChatProfile() {
        val controller = PlatformSessionController(
            initialMode = PlatformProfile.WINDOWS,
        )
        var capturedUa: String? = null
        var capturedOrigin: String? = null
        var capturedInternalHeader: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor(PlatformHeaderInterceptor(controller))
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUa = req.header("User-Agent")
                capturedOrigin = req.header("Origin")
                capturedInternalHeader = req.header(PlatformHeaderInterceptor.HEADER_INTERNAL_PLATFORM_OVERRIDE)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val req = okhttp3.Request.Builder().url("https://auth.lochat.com/auth/login").build()
        client.newCall(req).execute().close()

        assertEquals(PlatformProfile.WINDOWS.userAgent, capturedUa)
        assertFalse(capturedUa.orEmpty().contains("okhttp", ignoreCase = true))
        assertEquals("https://app.lochat.com", capturedOrigin)
        assertNull(capturedInternalHeader)
    }

    @Test
    fun startEmailLogin_autoFallbacksToAllowedPlatformWhenWindowsRejected() = runTest {
        val controller = PlatformSessionController(
            initialMode = PlatformProfile.AUTO,
            initialEffective = PlatformProfile.WINDOWS,
        )
        val observedUserAgents = mutableListOf<String>()

        // Simulate an enterprise account whose admin policy ONLY allows iOS ("ios") and rejects Windows/macOS/Web
        val mockBackend = Interceptor { chain ->
            val req = chain.request()
            val ua = req.header("User-Agent").orEmpty()
            observedUserAgents += ua
            val jsonMedia = "application/json; charset=utf-8".toMediaType()

            if (ua.contains("iPhone; iOS")) {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"data":{"nextStep":"password","sessionTemp":"sess_ios_ok","userId":"@op:lochat.com"}}"""
                            .toResponseBody(jsonMedia)
                    )
                    .build()
            } else {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body(
                        """{"errcode":"M_PLATFORM_NOT_ALLOW","error":"Platform not allowed"}"""
                            .toResponseBody(jsonMedia)
                    )
                    .build()
            }
        }

        val httpClient = OkHttpClient.Builder()
            .addInterceptor(PlatformHeaderInterceptor(controller))
            .addInterceptor(mockBackend)
            .build()

        val authClient = LoChatAuthClient(httpClient, controller)
        val state = authClient.startEmailLogin("operator@lochat.com", WellKnownConfig())

        assertEquals(LoginFlowStep.PASSWORD, state.nextStep)
        assertEquals("sess_ios_ok", state.sessionTemp)
        assertEquals(PlatformProfile.IOS, state.resolvedPlatform)
        assertEquals(PlatformProfile.IOS, controller.effectiveProfile)
        assertEquals(2, observedUserAgents.size)
        assertTrue(observedUserAgents[0].contains("Electron"))
        assertTrue(observedUserAgents[1].contains("iPhone; iOS"))
    }

    @Test
    fun startEmailLogin_throwsClearErrorWhenAllPlatformsBlocked() = runTest {
        val controller = PlatformSessionController(initialMode = PlatformProfile.AUTO)
        val mockBackend = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden")
                .body(
                    """{"errcode":"M_PLATFORM_NOT_ALLOW","error":"Platform not allowed"}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }

        val httpClient = OkHttpClient.Builder()
            .addInterceptor(PlatformHeaderInterceptor(controller))
            .addInterceptor(mockBackend)
            .build()

        val authClient = LoChatAuthClient(httpClient, controller)
        var thrown: LoChatAuthException? = null
        try {
            authClient.startEmailLogin("blocked@lochat.com", WellKnownConfig())
        } catch (e: LoChatAuthException) {
            thrown = e
        }

        assertEquals("M_PLATFORM_NOT_ALLOW", thrown?.errcode)
        assertTrue(thrown?.message.orEmpty().contains("windows, ios, macos, web, ipados"))
    }

    @Test
    fun exchangeMatrixLoginToken_sendsOrgMatrixLoginJwtInsteadOfMatrixLoginToken() = runTest {
        val controller = PlatformSessionController(initialMode = PlatformProfile.WINDOWS)
        var observedLoginType: String? = null

        val mockHomeserver = Interceptor { chain ->
            val req = chain.request()
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            val rawReq = buf.readUtf8()
            observedLoginType = Regex(""""type"\s*:\s*"([^"]+)"""").find(rawReq)?.groupValues?.get(1)
            val jsonMedia = "application/json".toMediaType()

            if (observedLoginType == "org.matrix.login.jwt") {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"user_id":"@op:lochat.com","access_token":"syt_ok","device_id":"DEV1"}"""
                            .toResponseBody(jsonMedia)
                    )
                    .build()
            } else {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body(
                        """{"errcode":"M_FORBIDDEN","error":"Invalid login token"}"""
                            .toResponseBody(jsonMedia)
                    )
                    .build()
            }
        }

        val httpClient = OkHttpClient.Builder()
            .addInterceptor(PlatformHeaderInterceptor(controller))
            .addInterceptor(mockHomeserver)
            .build()

        val authClient = LoChatAuthClient(httpClient, controller)
        val session = authClient.exchangeMatrixLoginToken(
            homeserverUrl = "https://lochat.com",
            authUrl = "https://auth.lochat.com",
            loginToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test.sig",
        )

        assertEquals("org.matrix.login.jwt", observedLoginType)
        assertEquals("@op:lochat.com", session.userId)
        assertEquals("syt_ok", session.accessToken)
    }
}

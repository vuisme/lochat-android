package com.chguard.lochat.android.data.network

import com.chguard.lochat.android.data.model.PlatformProfile
import okhttp3.Interceptor
import okhttp3.Response

class PlatformSessionController(
    initialMode: PlatformProfile = PlatformProfile.AUTO,
    initialEffective: PlatformProfile = PlatformProfile.WINDOWS,
) {
    @Volatile
    var selectedMode: PlatformProfile = initialMode
        private set

    @Volatile
    var effectiveProfile: PlatformProfile =
        if (initialMode != PlatformProfile.AUTO) initialMode else initialEffective

    fun applyMode(mode: PlatformProfile) {
        selectedMode = mode
        if (mode != PlatformProfile.AUTO) {
            effectiveProfile = mode
        }
    }

    fun lockEffectiveProfile(profile: PlatformProfile) {
        if (profile != PlatformProfile.AUTO) {
            effectiveProfile = profile
        }
    }

    fun candidateProfilesForAuth(): List<PlatformProfile> {
        val mode = selectedMode
        if (mode != PlatformProfile.AUTO) {
            return listOf(mode)
        }
        val preferred = effectiveProfile.takeIf { it != PlatformProfile.AUTO } ?: PlatformProfile.WINDOWS
        return buildList {
            add(preferred)
            PlatformProfile.concreteProfiles().forEach { candidate ->
                if (candidate != preferred) add(candidate)
            }
        }
    }
}

/**
 * Replaces OkHttp's default "okhttp/4.x" User-Agent with an authorized LoChat client identity.
 * LoChat's auth server (auth.lochat.com) inspects User-Agent against the account's allowed
 * platforms list ([windows, macos, web, ios, ipados]) and rejects unrecognized UAs with M_PLATFORM_NOT_ALLOW.
 */
class PlatformHeaderInterceptor(
    private val controller: PlatformSessionController,
) : Interceptor {

    companion object {
        const val HEADER_INTERNAL_PLATFORM_OVERRIDE = "X-LoChat-Internal-Platform"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val overrideWire = original.header(HEADER_INTERNAL_PLATFORM_OVERRIDE)
        val profile = if (!overrideWire.isNullOrBlank()) {
            PlatformProfile.fromConcreteWire(overrideWire)
        } else {
            controller.effectiveProfile
        }

        val builder = original.newBuilder()
            .removeHeader(HEADER_INTERNAL_PLATFORM_OVERRIDE)
            .header("User-Agent", profile.userAgent)

        if (original.header("Accept") == null) {
            builder.header("Accept", "application/json, text/plain, */*")
        }

        val origin = profile.webOrigin
        if (!origin.isNullOrBlank()) {
            if (original.header("Origin") == null) {
                builder.header("Origin", origin)
            }
            if (original.header("Referer") == null) {
                builder.header("Referer", "$origin/")
            }
        }

        return chain.proceed(builder.build())
    }
}

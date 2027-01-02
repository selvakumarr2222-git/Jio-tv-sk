package com.omnijtv.app.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Adaptive load-error policy inspired by Fenyx JioTV Android TV:
 * - On Jio / local JioTV Go hosts: never drop HD rendition on transient 403/404/410 token glitches
 *   (return `null` from [getFallbackSelectionFor] so ExoPlayer retries quickly instead of falling back
 *   to SD for 60s).
 * - On external IPTV hosts: fail fast on dead manifests (404/410/5xx) instead of blocking ~15s on
 *   retries, while allowing 1 fast 500 ms retry on transient segment blips.
 */
@OptIn(UnstableApi::class)
class OmniLoadErrorHandlingPolicy(
    private val defaultMinRetryCount: Int = 3
) : DefaultLoadErrorHandlingPolicy(defaultMinRetryCount) {

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        val httpEx = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
        if (httpEx != null) {
            val host = httpEx.dataSpec.uri.host.orEmpty()
            val code = httpEx.responseCode
            if (isJioOrLocalHost(host) && code in RETRY_INSTEAD_OF_FALLBACK_CODES) {
                return null
            }
        }
        return super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val httpEx = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
        if (httpEx != null) {
            val host = httpEx.dataSpec.uri.host.orEmpty()
            val code = httpEx.responseCode
            val isManifest = loadErrorInfo.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST
            if (!isJioOrLocalHost(host)) {
                if (code == 404 || code == 410 || code >= 500) {
                    return if (isManifest) {
                        C.TIME_UNSET
                    } else if (loadErrorInfo.errorCount <= 1) {
                        500L
                    } else {
                        C.TIME_UNSET
                    }
                }
            } else if (code in RETRY_INSTEAD_OF_FALLBACK_CODES) {
                return (500L * loadErrorInfo.errorCount.coerceAtLeast(1)).coerceAtMost(3_000L)
            }
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int {
        return when (dataType) {
            C.DATA_TYPE_MANIFEST -> 2
            else -> defaultMinRetryCount
        }
    }

    companion object {
        private val RETRY_INSTEAD_OF_FALLBACK_CODES = setOf(403, 404, 410)

        internal fun isJioOrLocalHost(host: String): Boolean {
            val h = host.lowercase()
            return h.isBlank() ||
                h == "127.0.0.1" ||
                h == "localhost" ||
                h.startsWith("192.168.") ||
                h.startsWith("10.") ||
                h.contains("jiotv") ||
                h.contains("jio.com") ||
                h.contains("ril.com") ||
                h.contains("akamaized.net")
        }

        internal fun shouldFastFailExternalManifest(
            host: String,
            statusCode: Int,
            isManifest: Boolean
        ): Boolean = !isJioOrLocalHost(host) && isManifest && (statusCode == 404 || statusCode == 410 || statusCode >= 500)

        internal fun shouldRetryInsteadOfFallback(host: String, statusCode: Int): Boolean =
            isJioOrLocalHost(host) && statusCode in RETRY_INSTEAD_OF_FALLBACK_CODES
    }
}

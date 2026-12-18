package com.tvplayer.player

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

class TvLoadErrorHandlingPolicy : DefaultLoadErrorHandlingPolicy(MIN_LOADABLE_RETRY_COUNT) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val cause = loadErrorInfo.exception
        if (cause is HttpDataSource.InvalidResponseCodeException &&
            cause.responseCode in setOf(403, 404, 410)) {
            return if (loadErrorInfo.errorCount == 1) 300L else C.TIME_UNSET
        }
        val exponent = (loadErrorInfo.errorCount - 1).coerceIn(0, 4)
        return (300L * (1L shl exponent)).coerceAtMost(3_000L)
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = MIN_LOADABLE_RETRY_COUNT

    private companion object { const val MIN_LOADABLE_RETRY_COUNT = 4 }
}

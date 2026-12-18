package com.tvplayer.model

sealed interface ResolveState {
    data object Idle : ResolveState
    data class Resolving(val step: String) : ResolveState
    data class Ready(val source: StreamSource) : ResolveState
    data class Error(
        val inputUrl: String,
        val title: String,
        val detail: String,
        val isCloudflare: Boolean = false
    ) : ResolveState
}

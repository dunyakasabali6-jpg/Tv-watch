package com.tvplayer.model

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DohMode(val label: String) {
    SYSTEM("System DNS"),
    CLOUDFLARE("Cloudflare DoH (1.1.1.1)"),
    ADGUARD("AdGuard DoH")
}

data class PlayerSettings(
    val dohMode: DohMode = DohMode.SYSTEM,
    val afrEnabled: Boolean = true,
    val tunnelingEnabled: Boolean = false,
    val showStats: Boolean = false
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("tv_player_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<PlayerSettings> = _settings.asStateFlow()
    val current: PlayerSettings get() = _settings.value

    private fun load(): PlayerSettings {
        val ordinal = prefs.getInt(KEY_DOH_MODE, DohMode.SYSTEM.ordinal)
        return PlayerSettings(
            dohMode = DohMode.entries.getOrElse(ordinal) { DohMode.SYSTEM },
            afrEnabled = prefs.getBoolean(KEY_AFR, true),
            tunnelingEnabled = prefs.getBoolean(KEY_TUNNELING, false),
            showStats = prefs.getBoolean(KEY_STATS, false)
        )
    }

    fun setDohMode(value: DohMode) = update { it.copy(dohMode = value) }
    fun setAfrEnabled(value: Boolean) = update { it.copy(afrEnabled = value) }
    fun setTunnelingEnabled(value: Boolean) = update { it.copy(tunnelingEnabled = value) }
    fun setShowStats(value: Boolean) = update { it.copy(showStats = value) }

    private inline fun update(transform: (PlayerSettings) -> PlayerSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putInt(KEY_DOH_MODE, updated.dohMode.ordinal)
            .putBoolean(KEY_AFR, updated.afrEnabled)
            .putBoolean(KEY_TUNNELING, updated.tunnelingEnabled)
            .putBoolean(KEY_STATS, updated.showStats)
            .apply()
    }

    private companion object {
        const val KEY_DOH_MODE = "doh_mode"
        const val KEY_AFR = "afr_enabled"
        const val KEY_TUNNELING = "tunneling_enabled"
        const val KEY_STATS = "show_stats"
    }
}

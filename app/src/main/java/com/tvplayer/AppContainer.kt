package com.tvplayer

import android.content.Context
import com.tvplayer.model.SettingsStore
import com.tvplayer.network.NetworkModule
import com.tvplayer.player.PlayerController
import com.tvplayer.resolver.DiziboxStreamResolver

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val settingsStore = SettingsStore(appContext)
    val networkModule = NetworkModule(settingsStore)
    val streamResolver = DiziboxStreamResolver(networkModule)

    fun createPlayerController() = PlayerController(
        context = appContext,
        networkModule = networkModule,
        settingsStore = settingsStore
    )
}

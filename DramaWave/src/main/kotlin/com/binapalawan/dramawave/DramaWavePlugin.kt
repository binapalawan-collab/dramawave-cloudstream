package com.binapalawan.dramawave

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.BasePlugin

@CloudstreamPlugin
class DramaWavePlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(DramaWaveProvider())
    }
}

package com.zirakusa.gatewayhub.assistant

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zirakusa.gatewayhub.R

/** «Lucía» tile in the notification shade: tap to toggle Arka's always-alive background service. */
class ArkaTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (KeepAliveService.alive) KeepAliveService.stop(this)
        else KeepAliveService.start(this)
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = KeepAliveService.alive
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_lucia)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(if (on) R.string.tile_lucia_on else R.string.tile_lucia_off)
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) =
            requestListeningState(context, ComponentName(context, ArkaTile::class.java))
    }
}

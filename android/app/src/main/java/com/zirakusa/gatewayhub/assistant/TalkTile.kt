package com.zirakusa.gatewayhub.assistant

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zirakusa.gatewayhub.ArkaLaunch
import com.zirakusa.gatewayhub.R

/**
 * «Hablar con Arka» tile in the notification shade: opens the assistant with the microphone already on. It is the
 * gesture-navigation stand-in for holding the old home button, next to the corner swipe and the power-button hold that
 * reach Arka once it is the phone's digital assistant.
 */
class TalkTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_talk)
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(R.string.tile_talk_hint)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::open) else open()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        val intent = ArkaLaunch.assistant(this, listen = true)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }
}

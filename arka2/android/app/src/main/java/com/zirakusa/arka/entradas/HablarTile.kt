package com.zirakusa.arka.entradas

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zirakusa.arka.R
import com.zirakusa.gatewayhub.Idioma

/** «Hablar con Arka» en los ajustes rápidos. Con el teléfono bloqueado, primero hay que desbloquearlo. */
class HablarTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val boton = qsTile ?: return
        boton.state = Tile.STATE_INACTIVE
        boton.label = Idioma.textos(this).getString(R.string.atajo_hablar_largo)
        if (Build.VERSION.SDK_INT >= 29) boton.subtitle = Idioma.textos(this).getString(R.string.boton_hablar_detalle)
        boton.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::abre) else abre()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun abre() {
        val hablar = AtajoActivity.hablar(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, hablar, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(hablar)
        }
    }
}

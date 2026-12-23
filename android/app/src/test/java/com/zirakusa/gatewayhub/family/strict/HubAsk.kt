package com.zirakusa.gatewayhub.family.strict

import android.content.Context

/** Stands for SMS's HubAsk (its notification needs the app's own resources): it only counts. */
object HubAsk {
    var times = 0
    fun notify(context: Context): Boolean { times++; return context.packageName.isNotEmpty() }
}

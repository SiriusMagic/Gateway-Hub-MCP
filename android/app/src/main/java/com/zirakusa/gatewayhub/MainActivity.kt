package com.zirakusa.gatewayhub

import android.app.Activity
import android.os.Bundle

/** Arka's icon: opens the assistant, in Arka's one task, and goes. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ArkaIcon.load(this)
        startActivity(ArkaLaunch.assistant(this))
        finish()
    }
}

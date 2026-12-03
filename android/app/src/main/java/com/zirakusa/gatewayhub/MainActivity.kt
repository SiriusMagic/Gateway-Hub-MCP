package com.zirakusa.gatewayhub

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zirakusa.gatewayhub.data.KeystoreSessionStore
import com.zirakusa.gatewayhub.data.PackageScanner
import com.zirakusa.gatewayhub.data.ProviderLinker
import com.zirakusa.gatewayhub.ui.HomeScreen
import com.zirakusa.gatewayhub.ui.HubTab
import com.zirakusa.gatewayhub.ui.HubTheme
import com.zirakusa.gatewayhub.ui.HubViewModel
import com.zirakusa.gatewayhub.ui.LoginScreen
import com.zirakusa.gatewayhub.ui.openLucia

class MainActivity : ComponentActivity() {
    private val vm: HubViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HubViewModel(KeystoreSessionStore(applicationContext), BuildConfig.DEFAULT_HUB_URL, PackageScanner(applicationContext), ProviderLinker(applicationContext)) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ArkaIcon.load(this)
        if (intent.action != ACTION_MANAGE_HUB) {
            goToLucia()
            return
        }
        // Links and the owner token are on screen: no screenshots, no previews in Recents.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            HubTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                if (state.connected) HomeScreen(state, vm, HubTab.AGENTS)
                else LoginScreen(state, vm::connect)
            }
        }
    }

    /** The administration already open, brought to the front again (REORDER_TO_FRONT): it stays as it is. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_MANAGE_HUB) setIntent(intent)
    }

    private fun goToLucia() {
        openLucia(this)
        finish()
    }

    companion object {
        internal const val ACTION_MANAGE_HUB = "com.zirakusa.gatewayhub.action.MANAGE_HUB"
    }
}

package com.zirakusa.arka.red

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaNetGateSpec

/** JavaScript avisa de cuándo la persona ha pedido algo de internet. */
class ArkaNetGateModule(context: ReactApplicationContext) : NativeArkaNetGateSpec(context) {
    init {
        NetGate.abierta = false
    }

    override fun setOpen(open: Boolean) {
        NetGate.abierta = open
    }

    override fun invalidate() {
        NetGate.abierta = false
        super.invalidate()
    }
}

class ArkaNetGatePackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaNetGateSpec.NAME) ArkaNetGateModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(
            NativeArkaNetGateSpec.NAME to ReactModuleInfo(
                NativeArkaNetGateSpec.NAME,
                NativeArkaNetGateSpec.NAME,
                false, // canOverrideExistingModule
                false, // needsEagerInit
                false, // isCxxModule
                true, // isTurboModule
            ),
        )
    }
}

package com.zirakusa.arka

import android.app.Application
import android.system.Os
import com.facebook.react.PackageList
import com.facebook.react.ReactApplication
import com.facebook.react.ReactHost
import com.facebook.react.ReactNativeHost
import com.facebook.react.ReactPackage
import com.facebook.react.defaults.DefaultNewArchitectureEntryPoint.load
import com.facebook.react.defaults.DefaultReactHost.getDefaultReactHost
import com.facebook.react.defaults.DefaultReactNativeHost
import com.facebook.react.modules.network.OkHttpClientProvider
import com.facebook.react.soloader.OpenSourceMergedSoMapping
import com.facebook.soloader.SoLoader
import com.zirakusa.arka.asistente.ArkaAsistentePackage
import com.zirakusa.arka.codigo.ArkaCodigoPackage
import com.zirakusa.arka.download.DownloadPackage
import com.zirakusa.arka.entradas.ArkaEntradasPackage
import com.zirakusa.arka.migracion.ArkaMigracionPackage
import com.zirakusa.arka.motor.ArkaMotorPackage
import com.zirakusa.arka.ordenes.ArkaBrainPackage
import com.zirakusa.arka.paginas.ArkaPaginasPackage
import com.zirakusa.arka.red.ArkaNetGatePackage
import com.zirakusa.arka.red.NetGate
import com.zirakusa.arka.red.PuertaUrl
import com.zirakusa.arka.revisar.ArkaRevisarPackage
import com.zirakusa.arka.servidor.ArkaServidorPackage
import com.zirakusa.arka.salida.ArkaSalidaPackage
import com.zirakusa.arka.speech.SpeechPlaybackPackage
import com.zirakusa.arka.vista.ArkaVistaPackage
import com.zirakusa.arka.voz.ArkaCoherePackage
import com.zirakusa.gatewayhub.Arranque

class MainApplication : Application(), ReactApplication {

  override val reactNativeHost: ReactNativeHost =
      object : DefaultReactNativeHost(this@MainApplication) {
        override fun getPackages(): List<ReactPackage> =
            PackageList(this).packages.apply {
              // Packages that cannot be autolinked yet can be added manually here, for example:
              // add(MyReactNativePackage())
              add(KeepAwakePackage())
              add(HardwareInfoPackage())
              add(DownloadPackage())
              add(NavigationBarPackage())
              add(SpeechPlaybackPackage())
              add(ArkaNetGatePackage())
              add(ArkaBrainPackage())
              add(ArkaSalidaPackage())
              add(ArkaPaginasPackage())
              add(ArkaEntradasPackage())
              add(ArkaMotorPackage())
              add(ArkaMigracionPackage())
              add(ArkaVistaPackage())
              add(ArkaCoherePackage())
              add(ArkaAsistentePackage())
              add(ArkaCodigoPackage())
              add(ArkaRevisarPackage())
              add(ArkaServidorPackage())
            }

        override fun getJSMainModuleName(): String = "index"

        override fun getUseDeveloperSupport(): Boolean = BuildConfig.DEBUG

        override val isNewArchEnabled: Boolean = BuildConfig.IS_NEW_ARCHITECTURE_ENABLED
        override val isHermesEnabled: Boolean = BuildConfig.IS_HERMES_ENABLED
      }

  override val reactHost: ReactHost
    get() = getDefaultReactHost(applicationContext, reactNativeHost)

  override fun onCreate() {
    super.onCreate()
    // Lo primero: borrar las credenciales de versiones antiguas, y preparar la
    // salida a internet antes de que PuertaUrl cierre java.net.URL.
    Arranque.preparar(this)
    // La red va por una sola puerta. En desarrollo no se instala: Metro
    // necesita HTTP y WebSocket con el equipo.
    if (!BuildConfig.DEBUG) {
      PuertaUrl.instalar()
      OkHttpClientProvider.setOkHttpClientFactory {
        NetGate.cliente(OkHttpClientProvider.createClientBuilder())
      }
    }
    // Enable Adreno large buffer support on Qualcomm A7X/A8X GPUs.
    // The OpenCL backend in llama.rn self-gates on GPU family and the
    // cl_qcom_large_buffer extension — this is a no-op on non-Adreno devices.
    // Must be set before SoLoader.init so the native library picks it up.
    // See: https://github.com/ggml-org/llama.cpp/pull/20997
    Os.setenv("GGML_OPENCL_ADRENO_USE_LARGE_BUFFER", "1", true)
    Os.setenv("GGML_HEXAGON_HOSTBUF", "0", true)
    SoLoader.init(this, OpenSourceMergedSoMapping)
    if (BuildConfig.IS_NEW_ARCHITECTURE_ENABLED) {
      // If you opted-in for the New Architecture, we load the native entry point for this app.
      load()
    }
  }
}

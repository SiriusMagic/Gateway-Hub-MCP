plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zirakusa.arkaservidor"
    compileSdk = 36
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "com.zirakusa.arkaservidor"
        minSdk = 26
        // No subir a 37 sin pedir el permiso de red local de Android 17.
        targetSdk = 36
        versionCode = 4
        versionName = "1.1.0-a1"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release", "-DLLAMA_DIR=${property("llama.dir")}")
                // Las variantes de la CPU que se prueban al arrancar: motor/Motor.kt.
                targets += listOf("arka_motor", "ggml-cpu-android_armv8.0_1", "ggml-cpu-android_armv8.2_2", "ggml-cpu-android_armv8.6_1")
            }
        }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    androidResources { localeFilters += listOf("es", "en") }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // La firma de la familia: la de depuración de este equipo, que nunca entra en git.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // El instalador ocupa menos; Android las saca al instalar.
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // El TLS de las pruebas es Conscrypt, el de Android.
            it.systemProperty("robolectric.conscryptMode", "ON")
            it.maxHeapSize = "1g"
            // Las pantallas quedan en app/build/capturas.
            it.systemProperty("roborazzi.test.record", "true")
            for (p in listOf("motor.x86", "motor.modelo")) (findProperty(p) as String?)?.let { v -> it.systemProperty(p, v) }
            it.testLogging { showStandardStreams = findProperty("motor.x86") != null }
        }
    }
    sourceSets {
        // El cliente es el de Arka, sin copiarlo: con él habla el principal de un modelo repartido con su ayudante, y las pruebas con este servidor.
        getByName("main").java.srcDir("../../arka2/android/arka/src/main/java/com/zirakusa/telefonoservidor/cliente")
        // El motor de verdad, compilado para este equipo: solo si se dice dónde está (README, «Medir el motor»).
        if (project.hasProperty("motor.x86")) getByName("test").java.srcDir("src/testMotor/java")
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.zirakusa.gatewayhub"
    compileSdk = 36
    ndkVersion = "29.0.13113456"
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/CMakeLists.txt")
    //         version = "3.28.3"
    //     }
    // }
    defaultConfig {
        applicationId = "com.zirakusa.gatewayhub"
        minSdk = 26
        targetSdk = 35
        versionCode = 67
        versionName = "0.10.9"
        // Where llama.cpp's source already is (same pinned commit), for machines that can't download it: -PllamaSourceDir=…
        (project.findProperty("llamaSourceDir") as String?)?.let { dir ->
            externalNativeBuild { cmake { arguments += "-DFETCHCONTENT_SOURCE_DIR_LLAMA_CPP=$dir" } }
        }
        (project.findProperty("whisperSourceDir") as String?)?.let { dir ->
            externalNativeBuild { cmake { arguments += "-DFETCHCONTENT_SOURCE_DIR_WHISPER_CPP=$dir" } }
        }
        val hubUrl = (project.findProperty("gatewayHubUrl") as String?).orEmpty().trimEnd('/')
        buildConfigField("String", "DEFAULT_HUB_URL", "\"$hubUrl\"")
        // 64-bit ARM only, like Luma and Notas: the local model (llama.cpp) and Whisper only exist there.
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            it.systemProperty("roborazzi.test.record", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Installable build, signed like Stone's preview.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        create("phoneTest") {
            initWith(getByName("preview"))
            applicationIdSuffix = ".prueba"
            versionNameSuffix = "-prueba.5"
            matchingFallbacks += "release"
        }
    }
}
androidComponents {
    onVariants(selector().withBuildType("phoneTest")) { variant ->
        variant.outputs.forEach { it.versionCode.set(50) }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // The «API» chat with Claude: the official Anthropic SDK (its R8 rules come inside the library).
    implementation("com.anthropic:anthropic-java:3.24.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
}

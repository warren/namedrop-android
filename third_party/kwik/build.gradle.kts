// Kwik 0.12.5 (QUIC), LGPL-3.0: see COPYING.LESSER and third_party/README.md.
// Built as an Android library so it compiles against the Android API, not desktop Java.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "tech.kwik.core"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 35
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    api(libs.agent15)
    implementation(libs.hkdf)
    implementation(libs.siphash)
}

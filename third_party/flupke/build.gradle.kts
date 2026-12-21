// Flupke 0.9.6 (HTTP/3), LGPL-3.0: see COPYING.LESSER and third_party/README.md.
// Built as an Android library so it compiles against the Android API, not desktop Java.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "tech.kwik.flupke"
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
    api(project(":third_party:kwik"))
    api(libs.qpack) // the app's HTTP/3 client uses the QPACK encoder/decoder too
}

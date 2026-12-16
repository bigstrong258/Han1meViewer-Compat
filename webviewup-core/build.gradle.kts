plugins {
    alias(libs.plugins.com.android.library)
}

android {
    namespace = "com.norman.webviewup.lib"
    compileSdk = property("compile.sdk")?.toString()?.toIntOrNull()
    compileSdkMinor = property("compile.sdk.minor")?.toString()?.toIntOrNull()

    defaultConfig {
        minSdk = property("min.sdk")?.toString()?.toIntOrNull()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(libs.appcompat)
}

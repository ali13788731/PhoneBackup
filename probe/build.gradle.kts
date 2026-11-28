plugins {
    id("com.android.application")
}

// Empty test app: same package name + same keystore as the real app, NO code of the real app.
// -Pprobe=none -> no permissions at all ; -Pprobe=all -> exactly the permissions of the real app (no code).
val mode = (project.findProperty("probe") as String?) ?: "none"
val ks: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "ir.mrpc.probe"
    compileSdk = 34
    defaultConfig {
        applicationId = "ir.mrpc.phonebackuppro"
        minSdk = 29
        targetSdk = 34
        versionCode = 20
        versionName = "probe-$mode"
    }
    sourceSets.getByName("main").manifest.srcFile("manifests/$mode.xml")
    if (ks != null) {
        signingConfigs {
            create("release") {
                storeFile = file(ks)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

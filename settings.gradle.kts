pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "PhoneBackupPro"
include(":app")

// Play Protect probe (empty test app, same package + keystore): gradle :probe:assembleRelease -Pprobe=none|all
if (providers.gradleProperty("probe").isPresent) include(":probe")

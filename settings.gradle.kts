pluginManagement {
  includeBuild("build-logic")
  repositories {
    google()
    gradlePluginPortal()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositories {
    google()
    mavenCentral()
    maven("https://androidx.dev/storage/compose-compiler/repository/")
    // mobile-sync releases; older versions also live on Maven Central.
    maven("https://quran.github.io/mobile-sync/maven") {
      content { includeGroup("com.quran") }
    }
  }
}

include(":app")
include(":common:analytics")
include(":common:audio")
include(":common:bookmark")
include(":common:data")
include(":common:drawing")
include(":common:di")
include(":common:download")
include(":common:linebyline:data")
include(":common:linebyline:ui")
include(":common:mapper:imlaei")
include(":common:networking")
include(":common:pages")
include(":common:preference")
include(":common:reading")
include(":common:recitation")
include(":common:search")
include(":common:toolbar")
include(":common:translation")
include(":common:upgrade")
include(":common:ui:core")
include(":common:test-utils")
include(":feature:audio")
include(":feature:audiobar")
include(":feature:ayahbookmark")
include(":feature:autoquran")
include(":feature:downloadmanager")
include(":feature:firebase-analytics")
include(":feature:analytics-noop")
include(":feature:linebyline")
include(":feature:pagetheme")
include(":feature:qarilist")
include(":feature:recitation")
include(":feature:sync")
include(":pages:common:madani")
include(":pages:common:warsh")
include(":pages:data:madani")
include(":pages:data:warsh")
include(":pages:madani")

if (File(rootDir, "extras/settings-extra.gradle").exists()) {
  apply(File(rootDir, "extras/settings-extra.gradle"))
}

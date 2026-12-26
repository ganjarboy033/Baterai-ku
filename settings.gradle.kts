pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

// Plugin foojay-resolver-convention dihapus agar kompatibel langsung di GitHub Actions CI
// tanpa memerlukan toolchain auto-provisioning (JDK sudah disiapkan oleh actions/setup-java).

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Alarm Baterai"

include(":app")

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.example.f1countdown"
    compileSdk = 35
    defaultConfig { applicationId = namespace; minSdk = 31; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        val repo = System.getenv("GITHUB_REPOSITORY") ?: "OWNER/REPO"
        buildConfigField("String", "SCHEDULE_URL",
            "\"https://raw.githubusercontent.com/$repo/HEAD/app/src/main/assets/schedule.json\"")
    }
}

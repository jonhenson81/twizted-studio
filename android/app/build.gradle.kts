plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.twizted.studio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.twizted.studio"
        minSdk = 28
        targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 156
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 156}"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_PLATFORM=android-28") } }
    }
    // Stable signing variables are supplied only by GitHub Actions secrets.
    val stableKeystorePath = System.getenv("TWIZTED_KEYSTORE_PATH")
    val stableKeystorePassword = System.getenv("TWIZTED_KEYSTORE_PASSWORD")
    val stableKeyAlias = System.getenv("TWIZTED_KEY_ALIAS")
    val stableKeyPassword = System.getenv("TWIZTED_KEY_PASSWORD")
    if (!stableKeystorePath.isNullOrBlank() &&
        !stableKeystorePassword.isNullOrBlank() &&
        !stableKeyAlias.isNullOrBlank() &&
        !stableKeyPassword.isNullOrBlank()
    ) {
        signingConfigs {
            create("stableDebug") {
                storeFile = file(stableKeystorePath)
                storeType = "PKCS12"
                storePassword = stableKeystorePassword
                keyAlias = stableKeyAlias
                keyPassword = stableKeyPassword
            }
        }
        buildTypes {
            getByName("debug") {
                signingConfig = signingConfigs.getByName("stableDebug")
            }
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    androidResources { noCompress += listOf("gguf") }
}
dependencies {
    implementation(project(":coreai-sdk"))
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.sqlite:sqlite-ktx:2.4.0")
    implementation("net.zetetic:sqlcipher-android:4.6.1@aar")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
}
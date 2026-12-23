import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ── 签名配置 ─────────────────────────────────────────────────────────────────
// 签名密钥不进仓库。构建 release 时从 local.properties 或环境变量读取，例如：
//   local.properties:
//     n3deck.storeFile=keystore/release.jks
//     n3deck.storePassword=******
//     n3deck.keyAlias=******
//     n3deck.keyPassword=******
// 找不到密钥时 release 仍可构建（产物为未签名 APK），CI / 贡献者无需任何密钥。
val signingProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(propKey: String, envKey: String): String? =
    (signingProps.getProperty(propKey) ?: System.getenv(envKey))?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFile = signingValue("n3deck.storeFile", "N3DECK_STORE_FILE")
val releaseStorePassword = signingValue("n3deck.storePassword", "N3DECK_STORE_PASSWORD")
val releaseKeyAlias = signingValue("n3deck.keyAlias", "N3DECK_KEY_ALIAS")
val releaseKeyPassword = signingValue("n3deck.keyPassword", "N3DECK_KEY_PASSWORD")
val hasReleaseSigning = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
    .all { it != null } && rootProject.file(releaseStoreFile!!).exists()

android {
    namespace = "com.n3deck.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.n3deck.app"
        minSdk = 26
        targetSdk = 33
        versionCode = 10
        versionName = "1.2.5"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.12.2")
}
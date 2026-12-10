import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Optional release signing: create keystore.properties (storeFile, storePassword, keyAlias, keyPassword).
// Without it, release builds are signed with the debug key so the APK is still installable.
// Release signing, in order: CI secret FOLIO_SIGNING ("password:base64-keystore"), keystore.properties, debug key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
    val ci = System.getenv("FOLIO_SIGNING")
    if (!ci.isNullOrBlank() && ci.contains(':')) {
        val pw = ci.substringBefore(':')
        val ks = File(System.getProperty("java.io.tmpdir"), "folio-release.jks")
        ks.writeBytes(Base64.getMimeDecoder().decode(ci.substringAfter(':').trim()))
        setProperty("storeFile", ks.absolutePath); setProperty("storePassword", pw)
        setProperty("keyAlias", "folio"); setProperty("keyPassword", pw)
    }
}

android {
    namespace = "app.folio.booklets"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.folio.booklets"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "2").toInt()
        versionName = "2.0." + (System.getenv("VERSION_CODE") ?: "0")
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    androidResources {
        noCompress += listOf("woff2")
    }

    // The website (web/) is bundled as the app's UI, so app and site always share one codebase.
    sourceSets["main"].assets.srcDir(rootProject.file("web"))
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.webkit:webkit:1.13.0")
}

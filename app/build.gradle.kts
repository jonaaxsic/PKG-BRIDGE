import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}

fun signingValue(property: String, env: String): String? =
    System.getenv(env) ?: keystoreProperties.getProperty(property)

val releaseKeystorePath = signingValue("storeFile", "PKG_BRIDGE_KEYSTORE_FILE")
val hasReleaseKeystore = !releaseKeystorePath.isNullOrBlank()
val requireReleaseSigning = System.getenv("REQUIRE_RELEASE_SIGNING") == "true"

if (requireReleaseSigning && !hasReleaseKeystore) {
    throw GradleException(
        "Release signing is required but no keystore was configured. " +
            "Set PKG_BRIDGE_KEYSTORE_FILE/PKG_BRIDGE_KEYSTORE_PASSWORD/PKG_BRIDGE_KEY_ALIAS/" +
            "PKG_BRIDGE_KEY_PASSWORD or provide keystore.properties."
    )
}

android {
    namespace = "com.jonaaxsic.pkgbridge"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jonaaxsic.pkgbridge"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "1.0.2"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = rootProject.file(releaseKeystorePath!!)
                storePassword = signingValue("storePassword", "PKG_BRIDGE_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "PKG_BRIDGE_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "PKG_BRIDGE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Firma release persistente cuando hay keystore configurado; debug solo para
            // builds locales de prueba. Un release de CI exige la firma propia.
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

@file:Suppress("UnstableApiUsage")

import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun resolveSigningProp(propKey: String, envKey: String): String? =
    localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

val signingStoreFilePath = resolveSigningProp("dbtype.storeFile", "DBTYPE_STORE_FILE")
val signingStorePassword = resolveSigningProp("dbtype.storePassword", "DBTYPE_STORE_PASSWORD")
val signingKeyAlias = resolveSigningProp("dbtype.keyAlias", "DBTYPE_KEY_ALIAS")
val signingKeyPassword = resolveSigningProp("dbtype.keyPassword", "DBTYPE_KEY_PASSWORD")
val resolvedStoreFile = signingStoreFilePath?.let { rootProject.file(it) }?.takeIf { it.isFile }
val hasCustomSigning = resolvedStoreFile != null &&
    signingStorePassword != null &&
    signingKeyAlias != null &&
    signingKeyPassword != null

android {
    namespace = "com.zhengnan.dbtype"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.zhengnan.dbtype"
        minSdk = 31
        targetSdk = 37
        versionCode = 17
        versionName = "1.4.0"
    }

    signingConfigs {
        if (hasCustomSigning) {
            create("dbtype") {
                storeFile = resolvedStoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            if (hasCustomSigning) {
                signingConfig = signingConfigs.getByName("dbtype")
            }
        }
        release {
            if (hasCustomSigning) {
                signingConfig = signingConfigs.getByName("dbtype")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
            excludes += arrayOf("kotlin/**", "google/**", "**.bin")
        }
    }

    androidResources {
        noCompress += "sf_pro.ttf"
    }

    dependenciesInfo {
        includeInApk = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation-android:1.12.1")
    implementation("androidx.compose.ui:ui-android:1.12.1")
    implementation("androidx.compose.ui:ui-graphics-android:1.12.1")
    implementation("androidx.compose.ui:ui-text-android:1.12.1")
    implementation("androidx.compose.material:material-ripple:1.10.0")

    implementation("io.github.kyant0:backdrop:2.0.2")
    implementation("io.github.kyant0:shapes:1.2.1")
    implementation("io.github.kyant0:capsule:2.1.3")
    implementation("org.luckypray:dexkit:2.3.0")
}

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val versionCodeEnv = providers.environmentVariable("MYTOOL_VERSION_CODE").orNull?.toIntOrNull() ?: 1
val versionNameEnv = providers.environmentVariable("MYTOOL_VERSION_NAME").orNull?.takeIf { it.isNotBlank() } ?: "1.00"
val versionTagEnv = providers.environmentVariable("MYTOOL_VERSION_TAG").orNull?.takeIf { it.isNotBlank() } ?: "V1.00"

// R8 code shrinking, optimization, and resource shrinking (-dontobfuscate) are enabled by default for slim Release APKs.
// Pass -PreleaseMinify=false (or toggle workflow_dispatch minify=false) for unshrunk builds.
val enableReleaseMinify = providers.gradleProperty("releaseMinify").orElse("true").get().toBoolean()

val keystorePasswordEnv = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val keyAliasEnv = providers.environmentVariable("KEY_ALIAS").orNull
val keyPasswordEnv = providers.environmentVariable("KEY_PASSWORD").orNull

val releaseKeystoreFile = file("keystore.jks")
val hasReleaseSigning = releaseKeystoreFile.exists() &&
    !keystorePasswordEnv.isNullOrBlank() &&
    !keyAliasEnv.isNullOrBlank() &&
    !keyPasswordEnv.isNullOrBlank()

android {
    namespace = "cn.coppea.mytool"
    compileSdk = 36
    testBuildType = "release"

    defaultConfig {
        applicationId = "cn.coppea.mytool"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeEnv
        versionName = versionNameEnv

        buildConfigField("String", "VERSION_TAG", "\"$versionTagEnv\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = keystorePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = enableReleaseMinify
            isShrinkResources = enableReleaseMinify
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    // mochi-compose maps low-latency sound effects directly from uncompressed APK bytes
    androidResources {
        noCompress += listOf("wav")
        localeFilters += listOf("zh", "zh-rCN", "en")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

val isCi = providers.environmentVariable("CI").orNull.equals("true", ignoreCase = true)

androidComponents {
    beforeVariants(selector().withBuildType("debug")) { variantBuilder ->
        if (isCi) {
            variantBuilder.enable = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.mochi.compose)
    implementation(libs.mochi.icons)
    implementation(libs.mochi.ios)
    implementation(libs.mochi.nav.typed)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)

    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.coil.compose)
    implementation(platform(libs.sora.editor.bom))
    implementation(libs.sora.editor)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

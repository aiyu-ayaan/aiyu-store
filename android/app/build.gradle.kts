import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing from the gitignored keystore.properties; without it the release build is unsigned.
val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

// Name and number of the release, from the root package.json.
val manifest = groovy.json.JsonSlurper().parse(rootProject.file("../package.json")) as Map<*, *>

// Address of the store in a release. GitHub Actions passes the variable STORE_URL of the repository.
val storeUrl = System.getenv("STORE_URL")?.trimEnd('/')?.ifBlank { null } ?: "https://store.aiyu.co.in"
require(storeUrl.startsWith("https://")) { "STORE_URL must start with https://" }

android {
    namespace = "com.aiyu.store"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.aiyu.store"
        minSdk = 26
        targetSdk = 36
        versionCode = manifest["build"] as Int
        versionName = manifest["version"] as String
    }

    signingConfigs {
        keystore.getProperty("storeFile")?.let { path ->
            create("release") {
                storeFile = rootProject.file(path)
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            // The server of `pnpm server`, as an emulator sees it.
            buildConfigField("String", "STORE_URL", "\"${providers.gradleProperty("storeUrl").getOrElse("http://10.0.2.2:8090")}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            buildConfigField("String", "STORE_URL", "\"$storeUrl\"")
        }
    }

    // As fast as a release, but against the server of `pnpm server`: for judging motion.
    buildTypes.create("preview") {
        initWith(buildTypes["release"])
        applicationIdSuffix = ".dev"
        signingConfig = signingConfigs["debug"]
        matchingFallbacks += "release"
        buildConfigField("String", "STORE_URL", "\"${providers.gradleProperty("storeUrl").getOrElse("http://10.0.2.2:8090")}\"")
    }
    sourceSets["preview"].manifest.srcFile("src/debug/AndroidManifest.xml")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.compose.icons)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.material.kolor)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose)
    testImplementation(libs.junit)
}

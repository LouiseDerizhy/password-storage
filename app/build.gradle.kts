import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 compiles Kotlin itself (built-in Kotlin); only the Compose compiler plugin is applied.
    alias(libs.plugins.kotlin.compose)
    // @Serializable code generation for the export file format (part of kotlinx.serialization).
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "com.derizhy.passwordstorage"
    compileSdk {
        // Compose 1.13 requires API 37.1+; 37.2 is the latest stable platform.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.derizhy.passwordstorage"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "0.1.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing comes from keystore.properties at the repo root (gitignored, local only):
    //   storeFile, storePassword, keyAlias, keyPassword.
    // Without it (CI, fresh clone) the release APK is built unsigned instead of failing.
    // Keep the keystore backed up: an update signed with another key cannot be installed over the
    // app, and uninstalling deletes the vault.
    val keystoreFile = rootProject.file("keystore.properties")
    val releaseSigning = if (keystoreFile.isFile) {
        val props = Properties().apply { keystoreFile.inputStream().use(::load) }
        fun prop(name: String): String = requireNotNull(props.getProperty(name)) { "keystore.properties: missing $name" }
        signingConfigs.create("release") {
            storeFile = file(prop("storeFile"))
            storePassword = prop("storePassword")
            keyAlias = prop("keyAlias")
            keyPassword = prop("keyPassword")
            enableV2Signing = true
            enableV3Signing = true
        }
    } else {
        null
    }

    // The language is chosen in-app (Settings → Language). With Play's per-language splits, a phone
    // set to English would never download the Indonesian resources, so the switch would do nothing.
    bundle {
        language {
            enableSplit = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            releaseSigning?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

room {
    // Exported schemas are committed: every schema change needs a Migration (never destructive).
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    // Auto-lock when the whole app goes to background (ProcessLifecycleOwner ON_STOP).
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // BiometricPrompt with CryptoObject (security.md §1 biometric path); Compose launcher API.
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.biometric.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Non-secret key material storage (salts, Argon2 params, wrapped DEKs).
    implementation(libs.androidx.datastore.preferences)
    // Argon2id for PIN key derivation. It only uses androidx.annotation.@Keep from appcompat,
    // so appcompat is excluded to keep the dependency surface small.
    implementation(libs.argon2kt) {
        exclude(group = "androidx.appcompat")
    }

    // Encrypted database: Room on top of SQLCipher (whole DB file encrypted with the DEK).
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher.android)

    // Drag-and-drop reordering in Custom sort mode (v2-features.md §2; approved in CLAUDE.md).
    implementation(libs.reorderable)

    // Export file format (v2-features.md §3): pure Kotlin, JVM-testable JSON. Approved in CLAUDE.md.
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    // MigrationTestHelper for the schema-migration tests (v2-features.md §2). Test APK only.
    androidTestImplementation(libs.androidx.room.testing)
    // Compose UI test for search (v4-search.md §4). Test APK only; versions from the Compose BOM.
    // ui-test-manifest adds an empty test activity to the DEBUG manifest only (release unaffected).
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

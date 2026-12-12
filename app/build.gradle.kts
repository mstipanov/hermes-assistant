import java.util.Properties

plugins {
    id("com.android.application")
    // Reads app/google-services.json and wires a Firebase project into the build. The build FAILS
    // without that file, which is why the plugin is applied conditionally below: with
    // -PwithFcm=false a fresh clone builds without any Firebase project at all.
    id("com.google.gms.google-services") version "4.4.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.20"
}

// Two switches exist so the app can be built for someone else's server:
//
//   -PwithUpdater=false  no in-app updater: no distributor to poll, no Settings entry
//   -PwithFcm=false      no push: Firebase is never initialised, no token is requested
//
// Both default to true, so a plain build behaves exactly as before.
val withUpdater = (project.findProperty("withUpdater") as String?)?.toBooleanStrictOrNull() ?: true
val withFcm = (project.findProperty("withFcm") as String?)?.toBooleanStrictOrNull() ?: true

if (withFcm) apply(plugin = "com.google.gms.google-services")

// Release signing lives outside the repository (keystore.properties is
// gitignored). Without it `assembleRelease` produces an unsigned APK.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "hr.sting.hermes"
    compileSdk = 36

    defaultConfig {
        applicationId = "hr.sting.hermes"
        minSdk = 26
        targetSdk = 36
        versionCode = 92
        versionName = "0.60"
        // The in-app updater reads <channel base>/version and only installs APKs from that same
        // host. The build type no longer picks the channel: Settings does, so a beta install can
        // follow stable and a stable install can follow betas. These two fields are that
        // channel's defaults.
        //
        // SELF-HOSTING: these defaults point at this project's own distributor. Anyone building
        // the app for their own server must point both UPDATE_BASE_URL (Stable) and
        // UPDATE_BETA_BASE_URL (Beta) at their distributor (it must publish /version and host the
        // APK itself), or build with -PwithUpdater=false to drop the updater, the update check
        // and the Settings entry entirely.
        buildConfigField("String", "UPDATE_BASE_URL", "\"https://hermes-assistant.sting.hr\"")
        buildConfigField(
            "String",
            "UPDATE_BETA_BASE_URL",
            "\"https://hermes-beta.sting.hr\"",
        )
        buildConfigField("boolean", "UPDATE_ENABLED", withUpdater.toString())
        // Push is optional too: -PwithFcm=false leaves Firebase out of the build — the messaging
        // service stays disabled in the manifest, no token is ever requested, and device_status
        // reports an empty fcm_token.
        buildConfigField("boolean", "FCM_ENABLED", withFcm.toString())
        manifestPlaceholders["fcmEnabled"] = withFcm.toString()
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystoreProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
        // Test channel: the same code and the same release key, so a beta installs over the
        // stable app (and back). The "-beta<n>" suffix only changes the version name, e.g.
        // 0.47-beta1; pass -PbetaNumber=2 for a second beta of the same version. The APK lands
        // in app/build/outputs/apk/beta, which the distributor serves as hermes-beta.sting.hr;
        // the stable channel scans apk/release only, so a beta can never become the stable
        // release. Every published beta needs a higher versionCode, or the updater skips it.
        create("beta") {
            initWith(getByName("release"))
            versionNameSuffix = "-beta" + (project.findProperty("betaNumber") as String? ?: "1")
            signingConfig = signingConfigs.findByName("release")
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

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }

    lint {
        // The app is Compose-only: MainActivity is a ComponentActivity and there are no Fragments in
        // the build, so the FragmentActivity bug this check guards against (fragment < 1.3.0 not
        // calling super.onRequestPermissionsResult) cannot occur. Keep it reported, never fatal.
        warning += "InvalidFragmentVersionForActivityResult"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))

    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("Hermes-${output.versionName.get()}.apk")
        }
    }
}

/**
 * The job bundle is shipped inside the APK: `bootstrap/` is the one source of truth, and this
 * copies it into the assets the app reads at runtime. `preBuild` depends on it, so every build
 * carries the current scripts instead of a stale snapshot. The destination is gitignored.
 */
val syncBootstrap = tasks.register<Sync>("syncBootstrap") {
    from(rootProject.layout.projectDirectory.dir("bootstrap"))
    into(layout.projectDirectory.dir("src/main/assets/bootstrap"))
}

tasks.named("preBuild").configure { dependsOn(syncBootstrap) }

// AGP's Compose mapping producer asks for org.jetbrains.kotlin:compose-group-mapping:2.2.10,
// a version that was never published; align it with the Kotlin/Compose compiler used here.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name == "compose-group-mapping") {
            useVersion("2.4.20")
        }
    }
}


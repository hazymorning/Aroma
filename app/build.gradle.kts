plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "app.aroma"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.aroma"
        minSdk = 26
        targetSdk = 36
        versionCode = 23
        versionName = "1.6.0"
    }

    signingConfigs {
        val keystore = providers.environmentVariable("AROMA_KEYSTORE").orNull
        if (keystore != null) {
            val password = providers.environmentVariable("AROMA_KEYSTORE_PASSWORD").get()
            create("release") {
                storeFile = file(keystore)
                storePassword = password
                keyAlias = "aroma"
                keyPassword = password
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    androidResources {
        generateLocaleConfig = true
    }

    // The language setting offers all of Aroma's languages, so a bundle keeps them all.
    bundle {
        language {
            enableSplit = false
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.systemProperty("robolectric.dependency.repo.url", providers.gradleProperty("aroma.mavenCentralMirror").get())
                listOf("MEALIE_TEST_URL", "MEALIE_TEST_USER").forEach { name ->
                    test.inputs.property(name, providers.environmentVariable(name).orElse(""))
                }
            }
        }
    }

    lint {
        warningsAsErrors = true
        ignoreTestSources = true
        disable +=
            setOf(
                "AndroidGradlePluginVersion",
                "ComposeCompositionLocalUsage",
                "GradleDependency",
                "NewerVersionAvailable",
                "OldTargetApi",
            )
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime)

    implementation(libs.anthropic)
    implementation(libs.coil.compose)
    implementation(libs.jsoup)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)

    lintChecks(libs.compose.lint.checks)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
}

if (providers.gradleProperty("screenshots").isPresent) {
    android {
        sourceSets.getByName("test").kotlin.directories += "src/screenshots/kotlin"
        testOptions.unitTests.all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware") }
    }
    dependencies {
        testImplementation(libs.coil.test)
        testImplementation(libs.roborazzi)
        debugImplementation(libs.compose.ui.test.manifest)
    }
}

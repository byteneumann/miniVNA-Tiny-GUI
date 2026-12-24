plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.byteneumann.minivnatinygui"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.byteneumann.minivnatinygui"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val hasDslSigningConfig = android.buildTypes.getByName("release").signingConfig != null
        val apkSuffix = if (hasDslSigningConfig) {
            null
        } else {
            providers.gradleProperty("android.injected.signing.store.file")
                .map { if (it.isNotBlank()) ".apk" else "-unsigned.apk" }
                .orElse("-unsigned.apk")
        }
        variant.outputs.forEach { output ->
            output.outputFileName.set(
                if (apkSuffix == null) {
                    output.versionName.map { version -> "miniVNA-Tiny-GUI-$version.apk" }
                } else {
                    output.versionName.zip(apkSuffix) { version, suffix ->
                        "miniVNA-Tiny-GUI-$version$suffix"
                    }
                }
            )
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.usb.serial.`for`.android)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
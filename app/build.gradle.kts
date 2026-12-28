import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

val cloudAuthUrl = providers.gradleProperty("verdensvogter.cloudAuthUrl").orNull
val cloudBackupUrl = providers.gradleProperty("verdensvogter.cloudBackupUrl").orNull
require((cloudAuthUrl == null) == (cloudBackupUrl == null)) {
    "Set both verdensvogter.cloudAuthUrl and verdensvogter.cloudBackupUrl"
}

fun cloudBaseUrl(value: String?): String {
    if (value == null) return "\"\""
    val url = URI(value.trim())
    require(url.scheme == "https" && url.host != null && url.userInfo == null &&
        url.query == null && url.fragment == null && url.port in -1..65535
    ) { "Cloud base URLs must be HTTPS URLs without credentials, queries or fragments" }
    return "\"${url.toASCIIString().trimEnd('/')}/\""
}

android {
    namespace = "ru.glashiii.Verdensvogter"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "ru.glashiii.Verdensvogter"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "CLOUD_AUTH_URL", cloudBaseUrl(cloudAuthUrl))
        buildConfigField("String", "CLOUD_BACKUP_URL", cloudBaseUrl(cloudBackupUrl))
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            if (cloudAuthUrl == null) {
                buildConfigField("String", "CLOUD_AUTH_URL", "\"http://127.0.0.1:8080/\"")
                buildConfigField("String", "CLOUD_BACKUP_URL", "\"http://127.0.0.1:8082/\"")
            }
        }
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
}

ksp {
    arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.path)
}

dependencies {
    implementation(libs.retrofit)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.material)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

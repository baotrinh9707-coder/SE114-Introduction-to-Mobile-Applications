plugins {
    id("com.android.application") version "9.2.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

android {
    namespace = "vn.edu.uit.nearby.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "vn.edu.uit.nearby.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            val endpoint = providers.gradleProperty("nearbyDebugApiUrl")
                .orElse("http://10.0.2.2:18081/api/v1/").get()
            buildConfigField("String", "API_BASE_URL", "\"$endpoint\"")
        }
        release {
            val endpoint = providers.gradleProperty("nearbyReleaseApiUrl").orElse("").get()
            require(endpoint.isEmpty() || endpoint.startsWith("https://")) {
                "nearbyReleaseApiUrl requires an HTTPS URL."
            }
            buildConfigField("String", "API_BASE_URL", "\"$endpoint\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
}

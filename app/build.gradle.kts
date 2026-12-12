plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.menufacildelivery.celular"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.menufacildelivery.celular"
        // 24 = Android 7. Abaixo disso o aparelho nao recebe atualizacao de
        // seguranca ha anos, e nao e o celular que fica no balcao.
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }

    buildTypes {
        release {
            // sem minify: o aplicativo e pequeno e o APK vai ser instalado
            // na mao, nao baixado por rede de restaurante
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// So o que e preciso. Sem Retrofit, sem Compose: quanto menos biblioteca,
// menos coisa quebra num build que ninguem roda na propria maquina --
// quem compila e o GitHub Actions.
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    // lifecycleScope: é quem segura as chamadas de rede da tela
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}

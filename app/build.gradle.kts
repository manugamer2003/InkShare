plugins {
    alias(libs.plugins.android.application)
}

if (file("google-services.json").exists()) { apply(plugin = "com.google.gms.google-services") }

// Versión de prueba que convive con la normal en el mismo teléfono: poner la línea «prueba=true»
// en local.properties (ese archivo no se sube a GitHub). Necesita registrar en Firebase la app
// com.manuelperez.inkshare.prueba con la huella del PC donde se compila.
val pruebaBuild = rootProject.file("local.properties").takeIf { it.exists() }
    ?.readLines()?.any { it.trim().replace(" ", "") == "prueba=true" } == true

android {
    namespace = "com.manuelperez.inkshare"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.manuelperez.inkshare"
        minSdk = 24
        targetSdk = 37
        versionCode = 9
        versionName = "1.1.7"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Solo procesadores de móvil (ARM). Quita las copias x86 del lector de texto (~23 MB);
        // x86 solo lo usan emuladores y algunos Chromebook.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        if (pruebaBuild) {
            applicationIdSuffix = ".prueba"
            // Cada APK de prueba con un número de versión mayor que la anterior (minutos desde una fecha fija),
            // para que el instalador la trate siempre como una actualización.
            versionCode = ((System.currentTimeMillis() / 60_000L) - 29_412_000L).toInt().coerceAtLeast(10)
        }
        manifestPlaceholders["appLabel"] = if (pruebaBuild) "InkShare (prueba)" else "@string/app_name"
    }

    buildTypes {
        release {
            // R8: elimina código y recursos no usados. Las librerías traen sus propias reglas;
            // los recursos buscados por nombre se conservan en res/raw/keep.xml.
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.9.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("io.coil-kt:coil:2.7.0")
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
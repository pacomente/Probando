import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val servidor = (findProperty("cinetream.servidor") as String?).orEmpty().trim().trimEnd('/')
val versionApp = (findProperty("cinetream.version") as String?) ?: "2.0.0"
val numeroVersion = ((findProperty("cinetream.numero") as String?) ?: "1").toInt()

// Misma firma que la app de celular: clave propia si existe, si no la de prueba del repositorio
val firma = Properties().apply {
    val archivo = rootProject.file("firma.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
    System.getenv("CINETREAM_FIRMA_ARCHIVO")?.let { setProperty("archivo", it) }
    System.getenv("CINETREAM_FIRMA_CLAVE")?.let { setProperty("clave", it); setProperty("claveAlias", it) }
    System.getenv("CINETREAM_FIRMA_ALIAS")?.let { setProperty("alias", it) }
}
val conFirma = !firma.getProperty("archivo").isNullOrBlank() && file(firma.getProperty("archivo")).exists()

android {
    namespace = "com.cinetream.tv"
    compileSdk = 35

    defaultConfig {
        // El mismo identificador que la app de tele anterior: se instala encima
        applicationId = "com.cinetream.app.tv"
        minSdk = 23
        targetSdk = 35
        versionCode = numeroVersion + 1000
        versionName = versionApp
        buildConfigField("String", "SERVIDOR", "\"$servidor\"")
    }

    buildFeatures { compose = true; buildConfig = true }

    signingConfigs {
        create("prueba") {
            storeFile = rootProject.file("firma-prueba.jks")
            storePassword = "cinetream"
            keyAlias = "cinetream"
            keyPassword = "cinetream"
        }
        if (conFirma) create("cinetream") {
            storeFile = file(firma.getProperty("archivo"))
            storePassword = firma.getProperty("clave")
            keyAlias = firma.getProperty("alias") ?: "cinetream"
            keyPassword = firma.getProperty("claveAlias") ?: firma.getProperty("clave")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (conFirma) "cinetream" else "prueba")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Pruebas de pantallas en la computadora (Robolectric): ./gradlew :tv:testDebugUnitTest
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { prueba ->
                // Robolectric usa la copia de Android que baja Gradle (sin conexión propia)
                prueba.dependsOn(copiarAndroidRobolectric)
                prueba.systemProperty("robolectric.offline", "true")
                prueba.systemProperty("roborazzi.test.record", "true")
                prueba.systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric").get().asFile.absolutePath)
            }
        }
    }
}

val androidRobolectric: Configuration by configurations.creating
val copiarAndroidRobolectric by tasks.registering(Copy::class) {
    from(androidRobolectric)
    into(layout.buildDirectory.dir("robolectric"))
    // Pesa unos 150 MB: si ya está, no se vuelve a bajar
    onlyIf { !layout.buildDirectory.file("robolectric/android-all-instrumented-14-robolectric-10818077-i7.jar").get().asFile.exists() }
}

android.applicationVariants.all {
    val variante = this
    outputs.all {
        (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
            "cinetream-tele-${variante.versionName}${if (variante.buildType.name == "debug") "-prueba" else ""}.apk"
    }
}

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(compose)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.tv:tv-material:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation(compose)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.40.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.40.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidRobolectric("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
}

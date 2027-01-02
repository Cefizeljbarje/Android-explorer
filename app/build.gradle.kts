import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.androidexplorer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.androidexplorer"
        minSdk = 26
        targetSdk = 35
        // Številko različice nastavi CI (-PversionCode=N), lokalno je 1.
        val ciVersion = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionCode = ciVersion
        versionName = "2.1.$ciVersion"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Repozitorij, iz katerega aplikacija prenaša posodobitve (GitHub Releases).
        buildConfigField("String", "UPDATE_REPO", "\"Cefizeljbarje/Android-explorer\"")
    }

    // Ključ za razvojne gradnje je v repozitoriju, da je SHA-1 odtis vedno enak
    // (potrebno za Google Drive OAuth). Ključ za izdajo je zaseben: keystore.properties ali spremenljivke okolja.
    val releaseProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun releaseValue(key: String, env: String): String? = releaseProps.getProperty(key) ?: System.getenv(env)

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        val storePath = releaseValue("storeFile", "RELEASE_STORE_FILE")
        if (storePath != null) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = releaseValue("storePassword", "RELEASE_STORE_PASSWORD")
                keyAlias = releaseValue("keyAlias", "RELEASE_KEY_ALIAS")
                keyPassword = releaseValue("keyPassword", "RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Testi arhivov tečejo na JVM in na napravi (knjižnice se na Androidu lahko obnašajo drugače).
    sourceSets {
        for (set in listOf("test", "androidTest")) getByName(set) {
            java.srcDir("src/sharedTest/java")
            resources.srcDir("src/sharedTest/resources")
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.maxParallelForks = 2
        }
    }
    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/{LICENSE,NOTICE}*")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.1")

    // Slike / video sličice
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")

    // Oblak in strežniki
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.github.mwiede:jsch:0.2.23")

    // Arhivi: ZIP in 7z (tudi z geslom), tar, gz, bz2, xz
    implementation("net.lingala.zip4j:zip4j:2.11.6")
    implementation("org.apache.commons:commons-compress:1.28.0")
    // RAR do različice 7 (samo branje)
    implementation("com.github.junrar:junrar:8.1.2")
    implementation("org.tukaani:xz:1.10")

    // PDF: iskanje po besedilu, gesla, združevanje (izris opravi sistemski PdfRenderer)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Vgrajeni predvajalnik in posodobitve v ozadju
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")

    // Testi: izris zaslonov na JVM (Robolectric + Roborazzi)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.0")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

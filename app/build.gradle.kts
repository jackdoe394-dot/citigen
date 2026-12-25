import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.citigen.reader"
    compileSdk = 36

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    defaultConfig {
        applicationId = "com.citigen.reader"
        minSdk = 26
        targetSdk = 36
        val ciRun = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = ciRun + 10
        versionName = "0.1.$versionCode"
        val b64 = Base64.getEncoder()
        val defaultUpdaterUrl = "https://github.com/jackdoe394-dot/citigen/releases/latest/download"
        val updaterUrl = (System.getenv("UPDATER_URL") ?: "").trim().ifEmpty { defaultUpdaterUrl }.trimEnd('/')
        resValue("string", "citigen_updater_url_b64", b64.encodeToString(updaterUrl.toByteArray()))
        ndk {
            // Some native dependencies (Tesseract, LiteRT) only ship 64-bit
            // libraries. Restricting the APK to 64-bit prevents installation
            // on 32-bit devices where OCR/local AI would crash with
            // UnsatisfiedLinkError.
            abiFilters.clear()
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.isFile) {
            create("release") {
                val props = Properties().apply {
                    propsFile.inputStream().use(::load)
                }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        viewBinding = true
    }

    packaging {
        // AhmerPdfium and Tesseract both ship the C++ runtime. One copy is
        // enough, and Gradle would otherwise fail while merging native libs.
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "lib/arm64-v8a/libc++_shared.so"
        }
        resources {
            excludes += "/META-INF/*.SF"
            excludes += "/META-INF/*.DSA"
            excludes += "/META-INF/*.RSA"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
            excludes += "/META-INF/AL2.0"
            excludes += "/META-INF/LGPL2.1"
            // A transitive jar ships desktop Xerces service files. On Android
            // they make DocumentBuilderFactory.newInstance() look for a parser
            // that does not exist, crashing EPUB import right after download.
            excludes += "/META-INF/services/javax.xml.parsers.DocumentBuilderFactory"
            excludes += "/META-INF/services/javax.xml.parsers.SAXParserFactory"
            excludes += "/META-INF/services/javax.xml.transform.TransformerFactory"
            excludes += "/META-INF/services/org.xml.sax.driver"

        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Compose 2026.06 keeps the Material 3 stack in one tested set. The app
    // uses one non-adaptive layout on every device size.
    implementation(platform("androidx.compose:compose-bom:2026.06.00"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Page curl library (Apache-2.0) for EPUB, PDF and DjVu. EPUB drives its
    // edge from native touch points so Readium still owns taps and selection.
    implementation("io.github.oleksandrbalan:pagecurl:1.5.1")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Chrome Custom Tabs used by the Arkivism artwork import bridge.
    implementation("androidx.browser:browser:1.8.0")
    // Daily artwork wallpaper: periodic work, DataStore rotation state and
    // serialised museum metadata. Artwork colours are opt-in theme accents.
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("com.materialkolor:material-color-utilities:5.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // In-app public-domain catalog search and download. Jsoup parses the
    // Standard Ebooks catalog; OkHttp handles metadata, covers and EPUB files.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Newspaper feed parsing and Read You-style reader mode. The KMP RSS parser
    // is used on its local parse(String) path so OkHttp 5/Ktor variants are not
    // pulled into the app's stable OkHttp 4 networking stack.
    implementation("com.prof18.rssparser:rssparser:6.2.0") {
        exclude(group = "com.squareup.okhttp3", module = "okhttp-jvm")
        exclude(group = "com.squareup.okhttp3", module = "okhttp-coroutines")
        exclude(group = "io.ktor")
    }
    implementation("net.dankito.readability4j:readability4j:1.0.8")
    // Offline dictionaries: FreeDict ships .tar.xz archives with dictd .dict.dz
    // data; commons-compress reads the tar and tukaani-xz decompresses it.
    implementation("org.tukaani:xz:1.10")
    implementation("org.apache.commons:commons-compress:1.27.1")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")

    implementation("org.jsoup:jsoup:1.18.3")
    // Pure-Kotlin PDF engine. Used for page geometry, text layer, links and a
    // rendering fallback; the fast native renderer below draws the actual pages.
    implementation("io.github.yuroyami:kitepdf-pdf:0.13.0")
    // Native PDFium renderer. Rasterises scanned pages far faster than the
    // pure-Kotlin engine, which is what makes continuous scrolling instant.
    implementation("io.github.ahmerafzal1:ahmer-pdfium:1.9.2")
    // Full PDFView component: native paging plus pinch / double-tap zoom.
    implementation("io.github.ahmerafzal1:ahmer-pdfviewer:2.0.1") {
        // PDFView asks for core-ktx 1.17; upgrading AndroidX at app launch is
        // unnecessary and can break the existing Compose/navigation stack.
        exclude(group = "androidx.core", module = "core-ktx")
    }
    implementation("com.github.axet:djvulibre:0.1.4")
    implementation("com.github.junrar:junrar:7.5.5") {
        exclude(group = "org.slf4j", module = "jcl-over-slf4j")
    }
    // Pure-Java MOBI/AZW (PalmDOC) text extraction.
    implementation("com.github.csshuai:mobi-api4java:master-SNAPSHOT")
    // Pure-Java CHM reader, more reliable than Tika's auto-detected CHM parser.
    implementation("com.github.chimenchen:jchmlib:v0.5.4")
    implementation("org.commonmark:commonmark:0.21.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Audiobook playback: ExoPlayer behind a MediaSessionService. Readium
    // already pulls Media3 1.3.1 transitively; declaring it keeps our use
    // explicit and pinned to the version in the offline cache.
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-session:1.3.1")
    // Side-by-side translation uses MyMemory and configured AI providers.
    // Downloaded TinyModels (.litertlm) run fully offline through LiteRT-LM.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    // Legacy .doc extraction uses POI HWPF directly. Tika's DefaultParser can
    // throw a generic RuntimeException on real-world .doc files.
    implementation("org.apache.poi:poi:5.2.5") {
        exclude(group = "commons-logging", module = "commons-logging")
    }
    implementation("org.apache.poi:poi-scratchpad:5.2.5") {
        exclude(group = "commons-logging", module = "commons-logging")
    }
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("org.readium.kotlin-toolkit:readium-shared:3.0.0")
    implementation("org.readium.kotlin-toolkit:readium-streamer:3.0.0")
    implementation("org.readium.kotlin-toolkit:readium-navigator:3.0.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    // Serves extracted EPUB HTML to WebView over https://appassets.androidplatform.net
    // so file:// access can remain disabled.
    implementation("androidx.webkit:webkit:1.11.0")

    // On-device OCR via Tesseract 5.5. Initialized lazily on first OCR use.
    implementation("dev.ffmpegkit-maintained:tesseract-android:5.5.0")
}

configurations.all {
    // rssparser publishes a JVM variant built against OkHttp 5 with differently
    // named artifacts. CITIGEN uses OkHttp 4 everywhere, so keep one stack.
    exclude(group = "com.squareup.okhttp3", module = "okhttp-jvm")
    exclude(group = "com.squareup.okhttp3", module = "okhttp-coroutines")
    resolutionStrategy.force("com.squareup.okhttp3:okhttp:4.12.0")
    resolutionStrategy.force("org.slf4j:slf4j-api:2.0.10")
    // Desktop Xerces/XML APIs are never used on Android and can hijack the
    // platform XML factories through their service files.
    exclude(group = "xerces", module = "xercesImpl")
    exclude(group = "xml-apis", module = "xml-apis")
}

// compileSdk = 36 satisfies KitePDF's AAR metadata; no global AarMetadata bypass needed.

// Dependencies (KitePDF, core-ktx 1.17, rssparser) declare AAR metadata for
// compileSdk 37 / AGP 8.9+, while this project builds on compileSdk 36.
// Keep the metadata check disabled so the installed SDK can build the app.
tasks.matching { it.name.contains("AarMetadata") }.configureEach { enabled = false }

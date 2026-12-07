// Modified by SecretoTools, 2026 — based on Open Shelf (GPL-3.0), see NOTICE.md.
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Production signing (S-02). Release builds NEVER fall back to the debug key.
// Provide a properties file OUTSIDE the repository:
//   ./gradlew assembleRelease -Psecreto.signing=/secure/path/release-signing.properties
// with storeFile and keyAlias. Passwords come from SECRETO_STORE_PASSWORD / SECRETO_KEY_PASSWORD, which
// scripts/release.sh reads at a hidden prompt (they may also be in the file, but that is discouraged).
// See docs/SIGNING.md.
// ---------------------------------------------------------------------------
val signingFile: File? = (findProperty("secreto.signing") as String?)?.let { file(it) }
val signingProps: Properties? = signingFile?.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
val signingKeys = listOf("storeFile", "keyAlias")
fun signingSecret(name: String, env: String): String? =
    signingProps?.getProperty(name)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }

fun releaseSigningProblem(): String? {
    if (signingFile == null) return "no -Psecreto.signing=<path to release-signing.properties> was given"
    val p = signingProps ?: return "signing properties file not found: $signingFile"
    signingKeys.firstOrNull { p.getProperty(it).isNullOrBlank() }?.let { return "signing property '$it' is missing or empty" }
    if (signingSecret("storePassword", "SECRETO_STORE_PASSWORD") == null) return "no keystore password (run scripts/release.sh, which asks for it)"
    val store = File(p.getProperty("storeFile")).let { if (it.isAbsolute) it else File(signingFile.parentFile, it.path) }
    if (!store.isFile) return "keystore not found: $store"
    if (store.canonicalPath.startsWith(rootDir.canonicalPath + File.separator)) return "keystore must be stored outside the repository: $store"
    if (store.name == "debug.keystore" || p.getProperty("keyAlias").equals("androiddebugkey", ignoreCase = true)) return "the Android debug key must never sign a release"
    return null
}

// ---------------------------------------------------------------------------
// Catalog trust. Debug trusts only the development TEST key; release trusts only
// production keys passed with -Psecreto.catalogKeys and fails without them.
// ---------------------------------------------------------------------------
val devCatalogKeys = rootProject.file("catalog/dev/trusted-keys.txt").readText().trim()
val releaseCatalogKeys = (findProperty("secreto.catalogKeys") as String?).orEmpty().trim()
val releaseCatalogUrl = (findProperty("secreto.catalogUrl") as String?).orEmpty().trim()
val projectUrl = (findProperty("secreto.projectUrl") as String?).orEmpty().trim()

fun releaseCatalogProblem(): String? {
    if (releaseCatalogKeys.isEmpty()) return "no -Psecreto.catalogKeys=<keyId=hexKey;...> was given"
    val devIds = devCatalogKeys.split(';').map { it.substringBefore('=').trim() }
    val devValues = devCatalogKeys.split(';').map { it.substringAfter('=').trim().lowercase() }
    for (entry in releaseCatalogKeys.split(';')) {
        val id = entry.substringBefore('=').trim()
        val hex = entry.substringAfter('=', "").trim().lowercase()
        if (id.isEmpty() || hex.isEmpty() || !hex.matches(Regex("[0-9a-f]+"))) return "malformed catalog key entry '$entry'"
        if (id in devIds || hex in devValues || id.startsWith("test")) return "release builds must not trust the development test catalog key"
    }
    if (!releaseCatalogUrl.startsWith("https://")) return "-Psecreto.catalogUrl=https://... is required for release builds"
    val assets = file("src/release/assets")
    if (!File(assets, "catalog.json").isFile || !File(assets, "catalog.sig").isFile) return "src/release/assets/catalog.json and catalog.sig (production-signed) are required"
    return null
}

android {
    namespace = "com.secreto.tvstore"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.secreto.tvstore"
        minSdk = 23
        targetSdk = 36
        // -Psecreto.versionCode / versionName exist only for the self-update test build (docs/SIGNING.md §6).
        versionCode = (findProperty("secreto.versionCode") as String?)?.toInt() ?: 100
        versionName = (findProperty("secreto.versionName") as String?) ?: "1.0.0"
        buildConfigField("String", "PROJECT_URL", "\"$projectUrl\"")
    }

    signingConfigs {
        if (releaseSigningProblem() == null) {
            create("release") {
                val p = signingProps!!
                storeFile = File(p.getProperty("storeFile")).let { if (it.isAbsolute) it else File(signingFile!!.parentFile, it.path) }
                storePassword = signingSecret("storePassword", "SECRETO_STORE_PASSWORD")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = signingSecret("keyPassword", "SECRETO_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            // Development signing only (the SDK's local debug key). Never distributed.
            buildConfigField("String", "CATALOG_URL", "\"\"")
            buildConfigField("String", "CATALOG_KEYS", "\"$devCatalogKeys\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // No fallback: null when production signing is not configured; the check below fails the build.
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("String", "CATALOG_URL", "\"$releaseCatalogUrl\"")
            buildConfigField("String", "CATALOG_KEYS", "\"$releaseCatalogKeys\"")
        }
        // Performance measurement only: release optimisation (R8, shrinking, not debuggable) with the development
        // key and TEST-ONLY catalog trust. Never distributed; checkReleaseConfig still guards the real release.
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("String", "CATALOG_URL", "\"\"")
            buildConfigField("String", "CATALOG_KEYS", "\"$devCatalogKeys\"")
        }
    }
    sourceSets.getByName("benchmark").assets.srcDir("src/debug/assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

val checkReleaseConfig by tasks.registering {
    group = "verification"
    description = "Fails unless production signing and production catalog trust are configured."
    doLast {
        val problems = listOfNotNull(releaseSigningProblem(), releaseCatalogProblem())
        if (problems.isNotEmpty()) {
            throw GradleException("Release build refused:\n - " + problems.joinToString("\n - ") + "\nSee docs/SIGNING.md and docs/CATALOG.md.")
        }
    }
}
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(checkReleaseConfig)
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    val bom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260719")
}

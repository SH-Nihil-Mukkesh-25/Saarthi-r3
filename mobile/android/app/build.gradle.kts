import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("kotlin-android")
    id("dev.flutter.flutter-gradle-plugin")
}

val debugNetResDir = layout.buildDirectory.dir("generated/debugNetRes")
val saarthiLanIp = (project.findProperty("saarthi.lanIp") as String?)?.trim().orEmpty()
val saarthiOcrModelBaseUrl = (project.findProperty("saarthi.ocrModelBaseUrl") as String?)?.trim().orEmpty()

val ncnnVersion = "20261020"
val ncnnArchiveUrl = "https://github.com/Tencent/ncnn/releases/download/$ncnnVersion/ncnn-$ncnnVersion-android.zip"
val ncnnArchiveSha256 = "62a9edb493ceb42a5c9cbf2d3a79b3f44bff06c625134ffb64d183dcc42c25fc"
val ncnnExtractRoot = layout.buildDirectory.dir("third_party/ncnn/$ncnnVersion")
val ncnnPrebuiltDir = ncnnExtractRoot.map { it.dir("ncnn-$ncnnVersion-android") }

fun writeDebugNetworkSecurityConfig(dir: File, lanIp: String) {
    val xmlDir = File(dir, "xml")
    xmlDir.mkdirs()
    val extraDomain = if (lanIp.isNotEmpty() && lanIp !in listOf("localhost", "127.0.0.1", "10.0.2.2")) {
        "\n        <domain includeSubdomains=\"false\">$lanIp</domain>"
    } else {
        ""
    }
    File(xmlDir, "network_security_config.xml").writeText(
        """
        <?xml version="1.0" encoding="utf-8"?>
        <network-security-config>
            <domain-config cleartextTrafficPermitted="true">
                <domain includeSubdomains="false">localhost</domain>
                <domain includeSubdomains="false">127.0.0.1</domain>
                <domain includeSubdomains="false">10.0.2.2</domain>$extraDomain
            </domain-config>
        </network-security-config>
        """.trimIndent() + "\n"
    )
}

writeDebugNetworkSecurityConfig(debugNetResDir.get().asFile, saarthiLanIp)

android {
    namespace = "ai.saarthi"
    sourceSets {
        getByName("debug") {
            res.srcDir(debugNetResDir)
        }
    }
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion
    defaultConfig {
        applicationId = "ai.saarthi"
        minSdk = 26
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val escapedOcrBaseUrl = saarthiOcrModelBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "OCR_MODEL_BASE_URL", "\"$escapedOcrBaseUrl\"")
        // Maga mode (Tier C) is compiled only into the "maga" build type below.
        buildConfigField("boolean", "MAGA_MODE", "false")
        externalNativeBuild {
            cmake {
                cppFlags += listOf(
                    "-Os",
                    "-fvisibility=hidden",
                    "-fvisibility-inlines-hidden",
                    "-ffunction-sections",
                    "-fdata-sections",
                    "-fno-rtti",
                    "-fno-exceptions",
                )
                arguments += listOf(
                    "-DANDROID_STL=c++_static",
                    "-DNCNN_PREBUILT_DIR=${ncnnPrebuiltDir.get().asFile.absolutePath.replace("\\", "/")}",
                )
            }
        }
    }
    buildFeatures {
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
        }
        // Release code plus the medicine demo switches (short timers, wake mechanism) and nothing
        // else from debug. Owner decision 3. Built with: ./gradlew assembleDemo
        create("demo") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
        }
        // Maga mode (Tier C, docs/companion/MAGA_MIGRATION_TRACKER.md): acting for her, SMS
        // intake, server-side turn memory. Its code lives only in src/maga/, which release and
        // demo never compile. A build type, not a product flavor, so Flutter's flavorless
        // commands keep working. Built with: ./gradlew assembleMaga
        create("maga") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            buildConfigField("boolean", "MAGA_MODE", "true")
        }
    }
    sourceSets.getByName("maga").res.srcDir(debugNetResDir)
    // The medicine demo switches live in one directory shared by debug and demo only.
    sourceSets.getByName("debug").java.srcDir("src/medDemo/kotlin")
    sourceSets.getByName("demo").java.srcDir("src/medDemo/kotlin")
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    lint {
        disable += "PropertyEscape"
    }
}

flutter {
    source = "../.."
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}

val ensureNcnnPrebuilt = tasks.register("ensureNcnnPrebuilt") {
    group = "build setup"
    description = "Downloads (if absent), SHA-256 verifies, and extracts Tencent NCNN Android prebuilt."
    val cacheFile = File(gradle.gradleUserHomeDir, "saarthi-cache/ncnn-$ncnnVersion-android.zip")
    val outDir = ncnnExtractRoot.get().asFile
    val sentinel = File(outDir, "ncnn-$ncnnVersion-android/arm64-v8a/lib/libncnn.a")
    outputs.file(sentinel)
    doLast {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { inp ->
                val buf = ByteArray(65_536)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        cacheFile.parentFile.mkdirs()
        if (!cacheFile.exists() || sha256(cacheFile) != ncnnArchiveSha256) {
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            URI(ncnnArchiveUrl).toURL().openStream().use { inp ->
                tmp.outputStream().use { out -> inp.copyTo(out) }
            }
            val got = sha256(tmp)
            if (got != ncnnArchiveSha256) {
                tmp.delete()
                throw GradleException("NCNN archive SHA-256 mismatch: expected $ncnnArchiveSha256, got $got")
            }
            tmp.renameTo(cacheFile)
        }
        if (!sentinel.exists()) {
            outDir.mkdirs()
            val canonicalRoot = outDir.canonicalPath + File.separator
            ZipInputStream(cacheFile.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val dest = File(outDir, entry.name)
                    if (!dest.canonicalPath.startsWith(canonicalRoot)) {
                        throw GradleException("Unsafe zip entry: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile.mkdirs()
                        dest.outputStream().use { zis.copyTo(it) }
                    }
                }
            }
        }
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake") || name.startsWith("externalNativeBuild")) {
        dependsOn(ensureNcnnPrebuilt)
    }
}

/** Debug-only tools (Teach, crawl, replay, perception capture). Never in release or demo. */
val debugOnlyTokens = listOf(
    "ai.saarthi.teach",
    "TeachRecorder",
    "TeachBroadcastReceiver",
    // Debug-only KB crawler drives other apps' UI; it must never reach release.
    "ai.saarthi.crawl",
    "ScreenCrawler",
    "CrawlBroadcastReceiver",
    // Debug-only replay recorder and guidance debug panel.
    "ai.saarthi.debug",
    "SnapshotRecorder",
    "GuidanceDebugPanel",
    // Debug-only perception capture tool (writes genuine screenshots; Phase 5c).
    "PerceptionCaptureRecorder",
    "PERCEPTION_CAPTURE",
)

/** Medicine demo switches: allowed in debug and demo, never in release. */
val medDemoTokens = listOf(
    "companion.med.demo",
    "MedDemoFlags",
    "MedDemoReceiver",
    "MedDemoInit",
    "med.demo.SET",
    "saarthi_med_demo",
)

fun forbiddenTokenCheck(roots: List<File>, tokens: List<String>, what: String) {
    val violations = mutableListOf<String>()
    roots.filter { it.exists() }.forEach { root ->
        fileTree(root).matching {
            include("**/*.kt", "**/*.java", "**/*.xml")
        }.forEach { srcFile ->
            val content = srcFile.readText()
            tokens.forEach { token ->
                if (content.contains(token)) {
                    violations.add("${srcFile.path} contains forbidden token '$token'")
                }
            }
        }
    }
    if (violations.isNotEmpty()) {
        throw GradleException("$what Violations:\n" + violations.joinToString("\n"))
    }
}

tasks.register("verifyNoTeachModeInRelease") {
    group = "verification"
    description = "Fails the build if debug-only tools or medicine demo switches appear in src/main or src/release."
    doLast {
        forbiddenTokenCheck(
            listOf(file("src/main"), file("src/release")),
            debugOnlyTokens + medDemoTokens,
            "Teach Mode, debug tools and medicine demo switches must stay out of release!",
        )
    }
}

tasks.register("verifyDemoBuild") {
    group = "verification"
    description = "Fails the demo build if debug-only tools appear in src/main, src/demo or src/medDemo."
    doLast {
        forbiddenTokenCheck(
            listOf(file("src/main"), file("src/demo"), file("src/medDemo")),
            debugOnlyTokens,
            "The demo build may carry the medicine demo switches but no debug-only tools!",
        )
    }
}

tasks.configureEach {
    when (name) {
        "assembleRelease", "bundleRelease", "preReleaseBuild" -> dependsOn("verifyNoTeachModeInRelease")
        "assembleDemo", "bundleDemo", "preDemoBuild" -> dependsOn("verifyDemoBuild", "verifyNoTeachModeInRelease")
    }
}

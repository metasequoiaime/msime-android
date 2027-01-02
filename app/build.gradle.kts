import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val sherpaOnnxSha256 = "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"

val signingStore = providers.environmentVariable("MSIME_SIGNING_STORE").orNull
val buildNumber = providers.environmentVariable("MSIME_VERSION_CODE").map(String::toInt).orNull
val releaseVersionName = "0.2.0"
val releaseVersionCode = releaseVersionName.split(".").map(String::toInt).let { (major, minor, patch) ->
    (major + 1) * 1_000_000 + minor * 1_000 + patch
}
val trialAbi = providers.gradleProperty("msime.trialAbi").getOrElse("arm64-v8a")
val trialProbe = providers.gradleProperty("msime.trialProbe").isPresent

android {
    namespace = "app.msime.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.msime.android"
        minSdk = 28
        targetSdk = 34
        versionName = releaseVersionName
        versionCode = buildNumber ?: releaseVersionCode
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
        // Service label override so a debug build can coexist with another
        // installation of the release id on a test device.
        manifestPlaceholders["imeLabel"] = "@string/ime_name"

        ndk {
            // arm64-v8a / armeabi-v7a for devices, x86_64 so the APK also runs
            // on the x86_64 emulator.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-O2")
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (signingStore != null) {
            create("distribution") {
                storeFile = file(signingStore)
                storePassword = System.getenv("MSIME_SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("MSIME_SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("MSIME_SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            isMinifyEnabled = false
            // Debug builds install as app.msime.android.dev so they never clash
            // with an existing app.msime.android (upstream/release) install.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            manifestPlaceholders["imeLabel"] = "水杉输入法 dev"
        }
        create("trial") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-trial" + (buildNumber?.let { ".$it" } ?: "")
            signingConfig = signingConfigs.findByName("distribution")
        }
        create("beta") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".beta"
            signingConfig = signingConfigs.findByName("distribution")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    useLibrary("android.test.base")
    useLibrary("android.test.runner")

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "1536m"
            it.testLogging.setExceptionFormat("full")
        }
    }

    packaging {
        // Dictionaries are shipped as-is under assets/dict.
        jniLibs.useLegacyPackaging = true
        dex.useLegacyPackaging = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

val hostEngineDir = layout.buildDirectory.dir("host-engine")
val buildHostEngine = tasks.register<Exec>("buildHostEngine") {
    val script = rootProject.file("tools/host_engine.py")
    val library = hostEngineDir.map { it.file(System.mapLibraryName("msime")) }
    inputs.dir(rootProject.file("engine"))
    inputs.dir(file("src/main/cpp"))
    inputs.file(script)
    outputs.file(library)
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(python, "-B", script.path, library.get().asFile.path, System.getProperty("java.home"))
    doFirst {
        val folders = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        if (folders.none { File(it, "g++").canExecute() || File(it, "g++.exe").canExecute() }) {
            throw GradleException(
                "缺少 C++ 编译器 g++，单元测试要用它编本机引擎库。Linux：sudo apt install g++；" +
                    "macOS：xcode-select --install；Windows：在 WSL 里跑"
            )
        }
    }
}

val testForks = providers.gradleProperty("testForks")
    .orElse(providers.environmentVariable("CI").map { "1" })
    .orElse("2")
    .map(String::toInt)
val testForkEvery = providers.gradleProperty("testForkEvery").map(String::toLong).orElse(0L)
val excludedTests = providers.environmentVariable("TEST_SHARD_EXCLUDED")
    .map { path -> File(path).readLines().filter(String::isNotBlank) }
    .orElse(emptyList())

val robolectricSdk28: Configuration by configurations.creating { isTransitive = false }
val robolectricSdk29: Configuration by configurations.creating { isTransitive = false }
val robolectricSdk34: Configuration by configurations.creating { isTransitive = false }
val robolectricRuntimes = mapOf(28 to robolectricSdk28, 29 to robolectricSdk29, 34 to robolectricSdk34)
val robolectricRuntimeDir = layout.buildDirectory.dir("robolectric-runtimes")
val fetchRobolectricRuntimes = tasks.register<Sync>("fetchRobolectricRuntimes") {
    robolectricRuntimes.values.forEach { from(it) }
    into(robolectricRuntimeDir)
}

tasks.withType<Test>().configureEach {
    dependsOn(fetchRobolectricRuntimes)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricRuntimeDir.get().asFile.path)
    systemProperty("msime.robolectric.sdks", robolectricRuntimes.keys.joinToString(","))
    systemProperty("msime.targetSdk", checkNotNull(android.defaultConfig.targetSdk))
    dependsOn(buildHostEngine)
    systemProperty("java.library.path", hostEngineDir.get().asFile.path)
    val androidNine = "**/AndroidNineTest.class"
    if (providers.gradleProperty("androidNine").isPresent) include(androidNine) else exclude(androidNine)
    maxParallelForks = testForks.get()
    setForkEvery(testForkEvery.get())
    exclude(excludedTests.get())
    listOf("seeds", "models", "only", "names").forEach { name ->
        providers.gradleProperty("persona${name.replaceFirstChar(Char::uppercase)}").orNull?.let {
            systemProperty("msime.persona.$name", it)
        }
    }
}

androidComponents {
    onVariants { variant ->
        val shipped = if (variant.buildType == "debug") listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
        val left = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") - shipped.toSet()
        variant.packaging.jniLibs.excludes.addAll(
            left.flatMap { abi ->
                listOf("lib/$abi/libsherpa-onnx*.so", "lib/$abi/libonnxruntime.so")
            }
        )
    }
}

val sherpaOnnxArchive: Configuration by configurations.creating

val verifySherpaOnnx = tasks.register("verifySherpaOnnx") {
    val archive: FileCollection = sherpaOnnxArchive
    val expected = sherpaOnnxSha256
    dependsOn(archive)
    doLast {
        archive.forEach { file ->
            val actual = MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }
            if (actual != expected) throw GradleException("unexpected SHA-256 of ${file.name}: $actual")
        }
    }
}

tasks.configureEach {
    if (name == "preBuild") dependsOn(verifySherpaOnnx)
}

dependencies {
    sherpaOnnxArchive("com.k2fsa.sherpa:sherpa-onnx-static-link-onnxruntime:2.0.4@aar")
    implementation("com.k2fsa.sherpa:sherpa-onnx-static-link-onnxruntime:2.0.4@aar")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    robolectricSdk28("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i6")
    robolectricSdk29("org.robolectric:android-all-instrumented:10-robolectric-5803371-i6")
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i6")
}

abstract class NoticesTask : DefaultTask() {
    @get:InputFiles
    abstract val notices: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = output.get().asFile.resolve("notices")
        target.mkdirs()
        notices.forEach { it.copyTo(target.resolve(it.name), overwrite = true) }
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("beta")) { variant ->
    variant.outputs.forEach { it.versionCode.set(releaseVersionCode) }
    variant.packaging.jniLibs.excludes.addAll("lib/armeabi-v7a/**", "lib/x86/**", "lib/x86_64/**")
}

androidComponents.onVariants(androidComponents.selector().withBuildType("trial")) { variant ->
    variant.packaging.jniLibs.excludes.addAll(
        listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").filter { it != trialAbi }.map { "lib/$it/**" }
    )
    if (trialProbe) {
        variant.sources.java?.addStaticSourceDirectory("src/debug/kotlin")
        variant.sources.manifests.addStaticManifestFile("src/debug/AndroidManifest.xml")
    }
}

androidComponents.onVariants { variant ->
    val task = tasks.register<NoticesTask>("copy${variant.name.replaceFirstChar(Char::uppercase)}Notices") {
        notices.from(
            rootProject.file("LICENSE"),
            rootProject.file("licenses/LGPL-2.1.txt"),
            rootProject.file("NOTICE.md"),
            rootProject.file("licenses/Apache-2.0.txt"),
            rootProject.file("licenses/OFL-1.1.txt"),
            rootProject.file("licenses/GPL-3.0.txt"),
            rootProject.file("licenses/LGPL-3.0.txt"),
            rootProject.file("licenses/MPL-2.0.txt"),
            rootProject.file("licenses/MIT-pinyin-data.txt"),
            rootProject.file("licenses/dictionary-data.txt"),
            rootProject.file("licenses/CC-BY-4.0.txt"),
            rootProject.file("licenses/MIT-onnxruntime.txt"),
            rootProject.file("licenses/onnxruntime-third-party.txt"),
            rootProject.file("licenses/speech-libraries.txt"),
            rootProject.file("licenses/kenlm-exceptions.txt"),
            rootProject.file("contracts/assets.toml")
        )
    }
    variant.sources.assets?.addGeneratedSourceDirectory(task, NoticesTask::output)
}

val verifyJniSymbols = tasks.register("verifyJniSymbols") {
    dependsOn("mergeDebugNativeLibs")
    val engineMethods = file("src/test/resources/golden/jni-methods.txt")
    val moduleMethods = file("src/test/resources/golden/jni")
    val merged = layout.buildDirectory.dir("intermediates/merged_native_libs/debug")
    val toolchains = File(android.ndkDirectory, "toolchains/llvm/prebuilt")
    doLast {
        val declared = listOf("app.msime.android.core.MsimeEngine" to engineMethods) +
            moduleMethods.listFiles().orEmpty().map { it.name.removeSuffix(".txt") to it }
        val expected = declared
            .flatMap { (type, methods) ->
                methods.readLines()
                    .filter { it.isNotBlank() }
                    .map { "Java_" + type.replace('.', '_') + "_" + it.substringBefore(' ') }
            }
            .toSortedSet()
        val nm = toolchains.listFiles().orEmpty()
            .flatMap { listOf(File(it, "bin/llvm-nm"), File(it, "bin/llvm-nm.exe")) }
            .firstOrNull { it.isFile }
            ?: throw GradleException("llvm-nm not found under $toolchains")
        val libraries = merged.get().asFile.walk().filter { it.name == "libmsime.so" }.toList()
        if (libraries.isEmpty()) throw GradleException("libmsime.so not found under ${merged.get()}")
        for (library in libraries) {
            val process = ProcessBuilder(nm.path, "-D", "--defined-only", library.path)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("llvm-nm failed on $library: $output")
            val exported = output.lineSequence()
                .map { it.substringAfterLast(' ') }
                .filter { it.startsWith("Java_") }
                .toSortedSet()
            if (exported != expected) {
                throw GradleException(
                    "JNI symbols of ${library.parentFile.name}/libmsime.so differ from the Kotlin declarations; " +
                        "missing ${expected - exported}, extra ${exported - expected}"
                )
            }
        }
    }
}

tasks.configureEach {
    if (name == "assembleDebug") dependsOn(verifyJniSymbols)
}

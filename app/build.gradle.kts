plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.msime.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.msime.android"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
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
    }

    packaging {
        // Dictionaries are shipped as-is under assets/dict.
        jniLibs.useLegacyPackaging = false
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

val excludedTests = providers.environmentVariable("TEST_SHARD_EXCLUDED")
    .map { path -> File(path).readLines().filter(String::isNotBlank) }
    .orElse(emptyList())

tasks.withType<Test>().configureEach {
    dependsOn(buildHostEngine)
    systemProperty("java.library.path", hostEngineDir.get().asFile.path)
    exclude(excludedTests.get())
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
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

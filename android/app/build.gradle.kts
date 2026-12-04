import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val pinnedNdkVersion = "27.2.12479018"

// The Android project lives in <repo>/android, so the desktop sources it reads
// are one level above the Gradle root project.
val repoRoot = rootProject.projectDir.parentFile
val spektraEngineDir = File(repoRoot, "third_party/SpektraLab-Windows/engine")
val vulkanShaderDir = File(spektraEngineDir, "src/shaders/vulkan")
val generatedNativeDir = layout.buildDirectory.dir("generated/native")
val filmEdgeAssetsDir = layout.buildDirectory.dir("generated/filmEdgeAssets")
val filmEdgeShaderAssetsDir = layout.buildDirectory.dir("generated/filmEdgeShaderAssets")

// Resolved without touching the SDK at configuration time; the tasks fail with
// a precise message when the toolchain is missing.
val ndkOverride = providers.gradleProperty("filmedge.ndk").orNull
    ?: System.getenv("FILM_EDGE_ANDROID_NDK")
val resolvedNdkCandidates = buildList {
    ndkOverride?.let { add(it) }
    for (name in listOf("ANDROID_NDK_ROOT", "ANDROID_NDK_HOME")) {
        System.getenv(name)?.let { add(it) }
    }
    for (name in listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
        System.getenv(name)?.let { add(File(File(it, "ndk"), pinnedNdkVersion).path) }
    }
}
val resolvedGlslang = providers.gradleProperty("filmedge.glslang").orNull
    ?: System.getenv("FILM_EDGE_GLSLANG")

// The NDK's own CMake toolchain aborts the configure step (exit 0xC0000409)
// when its path holds non-ASCII characters, and the pinned toolchain lives
// under "Android 工具链". The project, build and CMake paths themselves are
// fine; only this one has to be ASCII. Point -Pfilmedge.ndk (or
// FILM_EDGE_ANDROID_NDK) at an ASCII path, for example a directory junction.
val effectiveNdkPath = ndkOverride ?: resolvedNdkCandidates.firstOrNull { File(it).isDirectory }
if (effectiveNdkPath != null && !effectiveNdkPath.all { it.code < 128 }) {
    throw GradleException(
        "The Android NDK path must be ASCII, but it resolves to: $effectiveNdkPath\n" +
            "CMake 3.31.1 crashes (0xC0000409) while loading the NDK toolchain from a non-ASCII path.\n" +
            "Create an ASCII alias, for example:\n" +
            "  cmd /c mklink /J C:\\fe-ndk \"$effectiveNdkPath\"\n" +
            "then build with -Pfilmedge.ndk=C:\\fe-ndk (or set FILM_EDGE_ANDROID_NDK).",
    )
}

// Extracts the upstream overscan sources with the exact boundaries of
// scripts/build-native-windows.cjs, without writing into third_party/.
abstract class PrepareSpektraNative : DefaultTask() {
    @get:InputFile
    abstract val overscanSource: RegularFileProperty

    @get:InputFile
    abstract val canvasShader: RegularFileProperty

    @get:InputFile
    abstract val lightShader: RegularFileProperty

    @get:InputFile
    abstract val vulkanGpuSource: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    private fun read(file: File) = file.readText().replace("\r\n", "\n")

    private fun write(file: File, text: String) {
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    private fun extract(text: String, opening: String, closing: String): String {
        val start = text.indexOf(opening)
        val end = text.indexOf(closing, start + opening.length)
        require(start >= 0 && end >= 0) {
            "The pinned SpektraLab source no longer contains \"${opening.trim()}\"."
        }
        return text.substring(start, end) + "\n"
    }

    // A mobile GPU offers far fewer storage buffers than spk_minilab's 13, and
    // the Vulkan backend refuses to start when the table demands more than the
    // device advertises. Only the surface kernel Film Edge dispatches is kept.
    private fun androidGpu(upstream: String): String {
        val tableOpen = "constexpr KernelSpec kKernels[] = {"
        val tableClose = "\n};"
        val start = upstream.indexOf(tableOpen)
        val end = upstream.indexOf(tableClose, start + tableOpen.length)
        require(start >= 0 && end >= 0) {
            "The pinned SpektraLab Vulkan kernel table could not be located."
        }
        val reduced = upstream.substring(0, start) +
            "$tableOpen\n    {\"fe_surface\", 6, kWorkgroup},\n};" +
            upstream.substring(end + tableClose.length)

        // storage_range_limit_ is private, so the host reads it through an
        // accessor added to the class rather than a free function.
        val privateMarker = "\nprivate:\n"
        val privateAt = reduced.indexOf(privateMarker)
        require(privateAt >= 0) { "The pinned SpektraLab VulkanGpu private section could not be located." }
        val accessor = "\n    // Film Edge: the device's real storage-buffer range, read before a frame's\n" +
            "    // buffers are allocated rather than after a dispatch has failed.\n" +
            "    uint64_t film_edge_storage_range_limit() const { return static_cast<uint64_t>(storage_range_limit_); }\n"
        val withAccessor = reduced.substring(0, privateAt) + accessor + reduced.substring(privateAt)

        val namespaceClose = "\n}  // namespace spk::gpu"
        val insertAt = withAccessor.lastIndexOf(namespaceClose)
        require(insertAt >= 0) { "The pinned SpektraLab namespace close could not be located." }
        val query = "\n\n" +
            "// The reduced table drops the upstream probes, so the host asks which kernels\n" +
            "// remain instead of assuming the full engine is present.\n" +
            "uint32_t film_edge_kernel_bindings(const char* name) {\n" +
            "    const KernelSpec* spec = find_kernel(name);\n" +
            "    return spec ? spec->bindings : 0u;\n" +
            "}\n\n" +
            "// 0 when the backend is not the Vulkan one.\n" +
            "uint64_t film_edge_max_storage_buffer_range(const Gpu* gpu) {\n" +
            "    const VulkanGpu* vulkan = dynamic_cast<const VulkanGpu*>(gpu);\n" +
            "    return vulkan ? vulkan->film_edge_storage_range_limit() : 0ull;\n" +
            "}\n"
        return withAccessor.substring(0, insertAt) + query + withAccessor.substring(insertAt)
    }

    @TaskAction
    fun prepare() {
        val out = outputDirectory.get().asFile
        out.mkdirs()
        val overscan = read(overscanSource.get().asFile)
        val canvas = read(canvasShader.get().asFile)
        val light = read(lightShader.get().asFile)
        val gpu = read(vulkanGpuSource.get().asFile)

        write(File(out, "imprint_types.inc"), extract(overscan, "struct Op {", "\n// Seven segments,"))
        write(
            File(out, "rasterise.inc"),
            extract(overscan, "// Off Apple: the same group drawn through edge_raster", "\n#endif  // __APPLE__"),
        )
        write(File(out, "date_blur.inc"), extract(overscan, "constexpr double kDateCoreMM", ";") + ";\n")
        write(
            File(out, "gate_flare_and_fog.glsl"),
            extract(canvas, "        const float d_gate = gate_sdf(sg);", "\n    }\n    dst[3u * i] = e.x;"),
        )
        write(
            File(out, "hole_light.glsl"),
            extract(light, "    if (P[P_PERFORATED] > 0.5) {", "\n    const float W = P[P_FILM_W]"),
        )
        write(File(out, "vulkan_gpu_android.cpp"), androidGpu(gpu))
    }
}

abstract class CompileFilmEdgeShader : DefaultTask() {
    @get:InputFile
    @get:Optional
    abstract val source: RegularFileProperty

    @get:InputFiles
    @get:Optional
    abstract val includeDirectories: ConfigurableFileCollection

    @get:Internal
    abstract val ndkCandidates: ListProperty<String>

    @get:Internal
    abstract val glslangOverride: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    // NDK r27's shader-tools ships shaderc (glslc) but no glslangValidator, so
    // both are accepted; the flags differ only in how the target is named.
    private data class ShaderCompiler(val executable: File, val targetFlags: List<String>)

    private fun resolveCompiler(): ShaderCompiler {
        glslangOverride.orNull?.let { override ->
            val file = File(override)
            if (!file.isFile) throw GradleException("filmedge.glslang does not exist: $override")
            val glslang = file.name.startsWith("glslangValidator")
            return ShaderCompiler(
                file,
                if (glslang) listOf("-V", "--target-env", "vulkan1.0") else listOf("-fshader-stage=compute", "--target-env=vulkan1.0"),
            )
        }
        val hosts = listOf("windows-x86_64", "linux-x86_64", "darwin-x86_64")
        for (candidate in ndkCandidates.get()) {
            val tools = File(candidate, "shader-tools")
            for (host in hosts) {
                val suffix = if (host.startsWith("windows")) ".exe" else ""
                val glslang = File(tools, "$host/glslangValidator$suffix")
                if (glslang.isFile) return ShaderCompiler(glslang, listOf("-V", "--target-env", "vulkan1.0"))
                val glslc = File(tools, "$host/glslc$suffix")
                if (glslc.isFile) return ShaderCompiler(glslc, listOf("-fshader-stage=compute", "--target-env=vulkan1.0"))
            }
        }
        throw GradleException(
            "No SPIR-V compiler was found under shader-tools/ in any of: ${ndkCandidates.get()}. " +
                "Install the NDK or set -Pfilmedge.glslang.",
        )
    }

    @TaskAction
    fun compile() {
        val shader = source.get().asFile
        if (!shader.isFile) {
            logger.lifecycle("Skipping $name: ${shader.name} is not present.")
            return
        }
        val compiler = resolveCompiler()
        val target = output.get().asFile
        target.parentFile.mkdirs()
        val includes = includeDirectories.files.filter { it.isDirectory }.map { "-I${it.invariantSeparatorsPath}" }
        val command = listOf(compiler.executable.absolutePath) + compiler.targetFlags +
            includes + listOf("-o", target.absolutePath, shader.absolutePath)

        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().use { it.readText() }
        val status = process.waitFor()
        if (log.isNotBlank()) logger.info(log)
        if (status != 0) throw GradleException("${compiler.executable.name} failed ($status):\n$log")
        if (!target.isFile || target.length() == 0L) {
            throw GradleException("${compiler.executable.name} reported success but wrote no SPIR-V to $target")
        }
        logger.lifecycle("Compiled ${shader.name} with ${compiler.executable.name} (${target.length()} bytes).")
    }
}

val prepareSpektraNative = tasks.register<PrepareSpektraNative>("prepareSpektraNative") {
    overscanSource.set(file(File(spektraEngineDir, "src/pipeline/overscan.cpp")))
    canvasShader.set(file(File(vulkanShaderDir, "spk_overscan_canvas.comp")))
    lightShader.set(file(File(vulkanShaderDir, "spk_overscan_light.comp")))
    vulkanGpuSource.set(file(File(spektraEngineDir, "src/gpu/vulkan_gpu.cpp")))
    outputDirectory.set(generatedNativeDir)
}

val syncFilmEdgeAssets = tasks.register<Copy>("syncFilmEdgeAssets") {
    from(File(repoRoot, "src/upstream-data.json"))
    from(File(repoRoot, "assets/fonts/spektra")) { into("fonts/spektra") }
    from(File(repoRoot, "assets/demo-street.jpg"))
    from(File(repoRoot, "LICENSE")) { into("legal") }
    from(File(repoRoot, "NOTICE.md")) { into("legal") }
    destinationDir = filmEdgeAssetsDir.get().asFile
}

val compileFilmEdgeShader = tasks.register<CompileFilmEdgeShader>("compileFilmEdgeShader") {
    dependsOn(prepareSpektraNative)
    source.set(layout.projectDirectory.file("src/main/cpp/surface_android.comp"))
    includeDirectories.from(generatedNativeDir, vulkanShaderDir)
    ndkCandidates.set(resolvedNdkCandidates)
    resolvedGlslang?.let { glslangOverride.set(it) }
    output.set(filmEdgeShaderAssetsDir.map { it.file("shaders/fe_surface.spv") })
}

android {
    namespace = "io.github.chocoorange27.filmedge"
    compileSdk = 35
    ndkVersion = pinnedNdkVersion

    defaultConfig {
        applicationId = "io.github.chocoorange27.filmedge"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.4.0-android"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++20"
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DFILMEDGE_GENERATED_NATIVE_DIR=${generatedNativeDir.get().asFile.absolutePath.replace('\\', '/')}",
                    "-DSPEKTRA_ENGINE_DIR=${spektraEngineDir.absolutePath.replace('\\', '/')}",
                )
                // The engine tree is read in place, so it must not be rebuilt
                // into a second copy under the Gradle build directory.
                ndkOverride?.let { arguments("-DANDROID_NDK=$it") }
            }
        }
    }

    signingConfigs {
        val ksPath = System.getenv("FILMEDGE_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && File(ksPath).isFile) {
            create("release") {
                storeFile = File(ksPath)
                storePassword = System.getenv("FILMEDGE_KEYSTORE_PASSWORD").orEmpty()
                keyAlias = System.getenv("FILMEDGE_KEY_ALIAS").orEmpty()
                keyPassword = System.getenv("FILMEDGE_KEY_PASSWORD").orEmpty()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Use the external release keystore when provided, otherwise sign with
            // the local debug key so sideloaded preview APKs remain directly installable.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.1"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].assets.srcDirs(filmEdgeAssetsDir, filmEdgeShaderAssetsDir)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// The generated native sources, the synced assets and the SPIR-V are all
// produced by tasks, so every consumer of those directories has to wait for
// them or a clean build races an incremental one.
val filmEdgeGeneratedTasks = listOf(syncFilmEdgeAssets, prepareSpektraNative, compileFilmEdgeShader)
tasks.named("preBuild") { dependsOn(filmEdgeGeneratedTasks) }
tasks.matching { it.name.startsWith("configureCMake") }.configureEach { dependsOn(filmEdgeGeneratedTasks) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(filmEdgeGeneratedTasks)
}

// Gradle hands the test worker its classpath through an @argfile, which the JVM
// reads with sun.jnu.encoding -- the Windows ANSI code page (GBK here), not
// file.encoding, and not overridable with -D. The repository path's "源码" is
// written as UTF-8 and read back as "婧愮爜", so every class under the repo
// fails to load with ClassNotFoundException. Staging the repo-local class
// outputs under the ASCII Gradle user home and handing the worker that
// directory alone keeps the argfile readable; the libraries are ASCII already.
val asciiTestRoot = File(gradle.gradleUserHomeDir, "filmedge-test-classes")

val stageTestClasses = tasks.register<Sync>("stageTestClasses") {
    dependsOn("compileDebugUnitTestKotlin")
    from(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) { into("main") }
    from(layout.buildDirectory.dir("tmp/kotlin-classes/debugUnitTest")) { into("test") }
    into(asciiTestRoot)
}

tasks.withType<Test>().configureEach {
    dependsOn(stageTestClasses)
    // AGP rebuilds this task's classpath from its own variants after the
    // script body runs, so the staged directory is prepended in doFirst.
    doFirst {
        classpath = files(File(asciiTestRoot, "main"), File(asciiTestRoot, "test")) +
            classpath.filter { file -> file.path.all { it.code < 128 } }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    implementation(libs.apksig)
    implementation(libs.dexlib2)
    implementation(libs.commons.compress)
}

application {
    mainClass = "app.riba.patcher.MainKt"
}

// ./gradlew patch -Papk=path/to/tiktok.apk
//
// Builds :mod, then the patcher, then puts the one into the other. Optional:
//   -Pout=dir            where the result goes (default build/out)
//   -Pkeystore=file      PKCS#12 keystore to sign with (default signing/riba.p12,
//                        created on first use)
//   -Ppackage=name       another package name, to install beside the official TikTok
//   RIBA_KEYSTORE_PASSWORD   its password (default "tikriba", fine for local builds)
val sdkDir: String = run {
    val local = rootProject.file("local.properties")
    val fromFile = if (local.exists()) Properties().apply { local.inputStream().use(::load) }.getProperty("sdk.dir") else null
    fromFile ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: ""
}
val aapt2: String = File(sdkDir, "build-tools").listFiles()
    ?.filter { File(it, "aapt2").exists() }
    ?.maxByOrNull { it.name.split('.').map { part -> part.toIntOrNull() ?: 0 }.fold(0L) { acc, n -> acc * 1000 + n } }
    ?.let { File(it, "aapt2").absolutePath }
    ?: "aapt2"

// Paths given on the command line are relative to where gradlew was run.
val here: File = gradle.startParameter.currentDir
val modApk: String = rootProject.file("mod/build/outputs/apk/release/mod-release-unsigned.apk").absolutePath
val baseApk = providers.gradleProperty("apk")
val outDir = providers.gradleProperty("out").orElse(rootProject.layout.buildDirectory.dir("out").get().asFile.path)
val keystore = providers.gradleProperty("keystore").orElse(rootProject.file("signing/riba.p12").path)
val packageName = providers.gradleProperty("package").orElse("")

tasks.register<JavaExec>("patch") {
    group = "riba"
    description = "Builds TikTok Riba into the TikTok apk given with -Papk=..."
    dependsOn(":mod:assembleRelease")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    val apk = baseApk
    val out = outDir
    val key = keystore
    val tool = aapt2
    val mod = modApk
    val cwd = here
    val pkg = packageName
    argumentProviders += CommandLineArgumentProvider {
        fun resolve(path: String) = File(path).let { if (it.isAbsolute) it else File(cwd, path) }.absolutePath
        val base = apk.orNull ?: throw GradleException("Say which TikTok apk to patch: ./gradlew patch -Papk=path/to/tiktok.apk")
        listOf(
            "--base", resolve(base),
            "--mod", mod,
            "--out", resolve(out.get()),
            "--aapt2", tool,
            "--keystore", resolve(key.get()),
            "--package", pkg.get(),
        )
    }
}

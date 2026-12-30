import org.gradle.kotlin.dsl.support.serviceOf

plugins { kotlin("jvm") version "2.4.21" }

repositories { google(); mavenCentral() }

val packaging: SourceSet by sourceSets.creating
val aapt: Configuration by configurations.creating
val r8: Configuration by configurations.creating
val androidJar: Configuration by configurations.creating { isTransitive = false }
val testAars: Configuration by configurations.creating { isTransitive = false }

val appVersionCode = "4"
val appVersionName = "2.1"
val hostOs = System.getProperty("os.name").lowercase()
val aaptPlatform = if ("win" in hostOs) "windows" else if ("mac" in hostOs) "osx" else "linux"
val aaptName = if (aaptPlatform == "windows") "aapt2.exe" else "aapt2"

val testJars by tasks.registering {
    val aars = files(testAars)
    val output = layout.buildDirectory.dir("test-jars")
    inputs.files(aars)
    outputs.dir(output)
    doLast {
        aars.forEach { aar ->
            val classes = zipTree(aar).matching { include("classes.jar") }.singleFile
            classes.copyTo(output.get().file("${aar.nameWithoutExtension}.jar").asFile, overwrite = true)
        }
    }
}

dependencies {
    val android = "org.robolectric:android-all:16-robolectric-13921718"
    compileOnly(android)
    androidJar(android)
    aapt("com.android.tools.build:aapt2:9.5.3-16666295:$aaptPlatform")
    r8("com.android.tools:r8:9.6.3")
    "packagingImplementation"("com.android.tools.build:apksig:9.5.3")
    testImplementation("org.robolectric:robolectric:4.18.1") { exclude(module = "nativeruntime-dist-compat") }
    testImplementation("junit:junit:4.13.2")
    testImplementation(android)
    testAars("androidx.test:monitor:1.8.0@aar")
    testAars("androidx.tracing:tracing:1.1.0@aar")
    testImplementation(fileTree(layout.buildDirectory.dir("test-jars")) { builtBy(testJars) })
    testImplementation("org.mockito:mockito-core:5.20.0")
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

val work = layout.buildDirectory.dir("apk").get().asFile
val gen = File(work, "gen")

val aaptBinary by tasks.registering(Copy::class) {
    from({ zipTree(aapt.singleFile) }) { include(aaptName) }
    into(File(work, "bin"))
}

val linkResources by tasks.registering {
    dependsOn(aaptBinary)
    inputs.dir("app"); outputs.dir(gen)
    val exec = serviceOf<ExecOperations>()
    doLast {
        val bin = File(work, "bin/$aaptName").apply { setExecutable(true) }.path
        exec.exec { commandLine(bin, "compile", "--dir", "app/res", "-o", "$work/res.zip") }
        exec.exec {
            commandLine(bin, "link", "-I", androidJar.singleFile.path, "--manifest", "app/AndroidManifest.xml",
                "--java", gen.path, "--min-sdk-version", "26", "--target-sdk-version", "36",
                "--version-code", appVersionCode, "--version-name", appVersionName, "--auto-add-overlay",
                "--proguard", "$work/keep.pro", "-o", "$work/resources.apk", "$work/res.zip")
        }
    }
}
sourceSets.main { java.srcDir(gen) }
tasks.compileKotlin { dependsOn(linkResources) }
tasks.compileJava { dependsOn(linkResources) }

val dex by tasks.registering(JavaExec::class) {
    dependsOn(tasks.jar)
    classpath = r8
    mainClass = "com.android.tools.r8.R8"
    val out = File(work, "dex")
    doFirst { out.deleteRecursively(); out.mkdirs() }
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--release", "--min-api", "26", "--lib", androidJar.singleFile.path, "--lib", System.getProperty("java.home"), "--output", out.path,
            "--pg-conf", "$work/keep.pro", "--pg-conf", "rules.pro", tasks.jar.get().archiveFile.get().asFile.path) +
            configurations.runtimeClasspath.get().files.map { it.path }
    })
}

val releaseKeystore = providers.environmentVariable("DODO_KEYSTORE").orNull
val keystore = releaseKeystore?.let(::File) ?: File(work, "debug.p12")
val keystorePassword = if (releaseKeystore != null) providers.environmentVariable("DODO_KEYSTORE_PASSWORD").get() else "android"

val debugKeystore by tasks.registering(Exec::class) {
    onlyIf { releaseKeystore == null && !keystore.exists() }
    doFirst { keystore.parentFile.mkdirs() }
    commandLine(
        File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-keystore", keystore.path,
        "-storetype", "PKCS12", "-alias", "debug", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
        "-storepass", keystorePassword, "-dname", "CN=Dodo Disque debug",
    )
}

tasks.register<JavaExec>("apk") {
    group = "build"
    description = "Builds and signs the APK."
    dependsOn(dex, debugKeystore)
    classpath = packaging.runtimeClasspath
    mainClass = "PackageKt"
    environment("DODO_KEYSTORE_PASSWORD", keystorePassword)
    args("$work/resources.apk", "$work/dex", keystore.path, "$work/Dodo-Disque.apk")
}

val testConfig by tasks.registering(WriteProperties::class) {
    destinationFile = layout.buildDirectory.file("test-config/com/android/tools/test_config.properties")
    property("android_resource_apk", "$work/resources.apk")
    property("android_merged_manifest", file("app/AndroidManifest.xml").path)
    property("android_custom_package", "io.github.kevinr99089.dododisque")
}
sourceSets.test { resources.srcDir(layout.buildDirectory.dir("test-config")) }
tasks.processTestResources { dependsOn(testConfig) }

tasks.test {
    systemProperty("robolectric.graphicsMode", "LEGACY")
    findProperty("localAndroidJars")?.let {
        systemProperty("robolectric.usePreinstrumentedJars", "false")
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", it)
    }
    testLogging {
        events("passed", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    maxHeapSize = "3g"
}

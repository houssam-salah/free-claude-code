import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

/** Repository root: the proxy's Python packages live there, not under android/. */
val repoRoot: File = rootProject.projectDir.parentFile

/** Python packages of the proxy that ship in the APK (tests, smoke and tooling stay out). */
val proxyPackages = listOf("api", "cli", "config", "core", "messaging", "providers")

val generatedPythonDir: Provider<Directory> = layout.buildDirectory.dir("generated/proxy-python")

val syncProxySources by tasks.registering(Sync::class) {
    description = "Copies the proxy's Python packages and env template into the app."
    into(generatedPythonDir)
    proxyPackages.forEach { pkg ->
        from(repoRoot.resolve(pkg)) {
            into(pkg)
            exclude("**/__pycache__/**", "**/*.pyc")
        }
    }
    from(repoRoot.resolve(".env.example")) {
        into("cli")
        rename { "env.example" }
    }
}

val generatedAssetsDir: Provider<Directory> = layout.buildDirectory.dir("generated/proxy-assets")

val syncEnvTemplate by tasks.registering(Sync::class) {
    description = "Bundles .env.example as the app's default configuration template."
    into(generatedAssetsDir)
    from(repoRoot.resolve(".env.example")) {
        rename { "env.example" }
    }
}

/** Optional release signing, read from android/keystore.properties (never committed). */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use(::load)
}

android {
    namespace = "com.freeclaudecode.proxy"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.freeclaudecode.proxy"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "2.0.0"

        ndk {
            // Native wheels in android/wheels are built for arm64-v8a (all modern phones).
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs.useLegacyPackaging = false
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedAssetsDir)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

chaquopy {
    defaultConfig {
        version = "3.14"
        pip {
            // Cross-compiled native wheels (see android/build-wheels.sh); pure wheels from PyPI.
            options("--find-links", rootProject.file("wheels").absolutePath)
            install("-r", "requirements-android.txt")
        }
        pyc {
            src = true
            pip = true
        }
    }
    sourceSets {
        getByName("main") {
            srcDir("src/main/python")
            srcDir(generatedPythonDir)
        }
    }
}

tasks.named("preBuild") {
    dependsOn(syncProxySources, syncEnvTemplate)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("PythonSources") }.configureEach {
    dependsOn(syncProxySources)
}

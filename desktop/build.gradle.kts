import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    id("org.jetbrains.compose") version "1.13.0"
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}

val engineBundle = providers.gradleProperty("suwayomiBundle").orElse(providers.environmentVariable("MIHON_SUWAYOMI_BUNDLE"))
val avifBundle = providers.gradleProperty("libavifBundle").orElse(providers.environmentVariable("MIHON_LIBAVIF_BUNDLE"))
val appResources = layout.buildDirectory.dir("app-resources")
val stageEngine = tasks.register<Sync>("stageEngine") {
    from(engineBundle.map { file(it) }) {
        include("bin/Suwayomi-Server.jar", "jre/**", "notices/**")
        into("engine")
    }
    from(avifBundle.map { file(it) }) {
        include("avifdec.exe", "notices/**")
        into("avif")
    }
    into(appResources.map { it.dir("common") })
}

val verifyPackageDependencies = tasks.register("verifyPackageDependencies") {
    doLast {
        val resources = appResources.get().dir("common").asFile
        check(resources.resolve("engine/bin/Suwayomi-Server.jar").isFile && resources.resolve("engine/jre/bin/java.exe").isFile) {
            "Supply the extracted Suwayomi Windows bundle with -PsuwayomiBundle=<path>."
        }
        check(resources.resolve("avif/avifdec.exe").isFile) {
            "Supply the extracted libavif Windows bundle with -PlibavifBundle=<path>."
        }
    }
    dependsOn(stageEngine)
}

compose.desktop {
    application {
        mainClass = "mihon.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Mihon for Windows"
            packageVersion = "0.1.0"
            modules("java.net.http", "jdk.crypto.ec")
            appResourcesRootDir.set(appResources)
            windows {
                menu = true
                perUserInstall = true
                upgradeUuid = "8d523345-6421-4785-89fd-641aaccf3227"
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    dependsOn(verifyPackageDependencies)
}

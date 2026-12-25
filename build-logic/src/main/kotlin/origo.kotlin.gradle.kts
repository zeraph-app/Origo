import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-library`
    kotlin("jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        freeCompilerArgs.add("-Xjdk-release=21")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching(listOf("plugin.yml", "paper-plugin.yml", "bungee.yml", "velocity-plugin.json", "fabric.mod.json", "META-INF/neoforge.mods.toml")) {
        expand("version" to version)
    }

    // Releases of the same version are told apart by their build number.
    val build = providers.gradleProperty("buildNumber").map { " (build $it)" }.getOrElse("")
    inputs.property("build", build)
    filesMatching("origo-version.txt") {
        expand("version" to version + build)
    }
}

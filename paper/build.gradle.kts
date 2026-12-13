plugins {
    id("pantheon.plugin-jar")
    alias(libs.plugins.run.paper)
}

repositories {
    maven("https://repo.extendedclip.com/releases/") { content { includeGroup("me.clip") } }
}

dependencies {
    compileOnly(libs.paper.api)
    compileOnly(libs.jspecify)
    compileOnly(libs.placeholderapi) { isTransitive = false }
    implementation(project(":core"))
    implementation(project(":agora-client"))
    implementation(libs.snakeyaml)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.mockbukkit)
    testImplementation(libs.placeholderapi) { isTransitive = false }
    testImplementation(libs.awaitility)
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.paper.api.mockbukkit) // MockBukkit needs the Paper build it was made for
    testRuntimeOnly(libs.sqlite.jdbc) // Paper ships sqlite-jdbc at runtime
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks {
    shadowJar {
        relocate("org.yaml.snakeyaml", "de.kalypzo.pantheon.lib.snakeyaml")
    }
    runServer {
        minecraftVersion("26.3")
    }
    processResources {
        val version = project.version.toString()
        inputs.property("version", version)
        filesMatching("plugin.yml") { expand("version" to version) }
    }
}

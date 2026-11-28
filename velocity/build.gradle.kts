plugins {
    id("pantheon.plugin-jar")
}

// E19: no dependency on core; Velocity ships its own Adventure.
dependencies {
    compileOnly(libs.velocity.api)
    annotationProcessor(libs.velocity.api)
    implementation(project(":agora-client"))
    implementation(libs.grpc.stub) // AgoraFutureStub signatures

    testImplementation(libs.velocity.api)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The @Plugin version comes from the Gradle version (a release tag sets it via -Pversion)
val generateBuildConstants = tasks.register<Copy>("generateBuildConstants") {
    val version = project.version.toString()
    inputs.property("version", version)
    from("src/main/templates")
    into(layout.buildDirectory.dir("generated/sources/templates"))
    expand("version" to version)
}
sourceSets.main { java.srcDir(generateBuildConstants) }

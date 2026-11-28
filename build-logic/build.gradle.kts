plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    // pantheon.publishing-conventions: Maven Central publishing and signing
    implementation("com.vanniktech:gradle-maven-publish-plugin:0.37.0")
    // pantheon.plugin-jar: keep in sync with `shadow` in gradle/libs.versions.toml (build-logic cannot read the catalog)
    implementation("com.gradleup.shadow:shadow-gradle-plugin:9.6.1")
}

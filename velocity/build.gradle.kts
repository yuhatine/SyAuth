plugins {
    id("java-library")
    alias(libs.plugins.shadow)
}

// Velocity 4.x requires Java 25 to compile and run. The shared core module stays on Java 17
// bytecode; only this proxy artifact targets 25.
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

dependencies {
    compileOnly(libs.velocity.api)
    testImplementation(libs.velocity.api)
    implementation(project(":core"))
    implementation(libs.snakeyaml)
}

tasks.shadowJar {
    archiveBaseName.set("SyAuth-velocity")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    destinationDirectory.set(layout.buildDirectory.dir("libs"))

    relocate("org.yaml.snakeyaml", "com.syauth.libs.snakeyaml")
    relocate("com.zaxxer.hikari", "com.syauth.libs.hikari")
    relocate("com.mysql", "com.syauth.libs.mysql")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

tasks.named("build") {
    dependsOn(tasks.shadowJar)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

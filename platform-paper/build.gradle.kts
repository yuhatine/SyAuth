plugins {
    alias(libs.plugins.shadow)
    alias(libs.plugins.run.paper)
}

dependencies {
    compileOnly(libs.paper.api)
    testImplementation(libs.paper.api)
    compileOnly(libs.log4j.core)
    compileOnly(libs.floodgate.api)
    testImplementation(libs.log4j.core)
    testRuntimeOnly(libs.sqlite.jdbc)
    implementation(project(":core"))
    implementation(project(":api"))
}

tasks.processResources {
    val props = mapOf(
        "name" to "SyAuth",
        "main" to "com.syauth.platform.paper.SyAuthPlugin",
        "version" to project.version.toString(),
        "apiVersion" to "1.18",
        "authors" to "SyAuth, omnifyproject",
        "description" to "SyAuth authentication and anti-bot plugin for Paper servers."
    )
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
    }
    from(rootProject.file("THIRD-PARTY-NOTICES.md")) {
        rename { "THIRD-PARTY-NOTICES.txt" }
    }
}


tasks.shadowJar {
    archiveBaseName.set("SyAuth")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    destinationDirectory.set(layout.buildDirectory.dir("libs"))

    relocate("org.bouncycastle", "com.syauth.libs.bouncycastle")
    relocate("com.zaxxer.hikari", "com.syauth.libs.hikari")
    relocate("com.mysql", "com.syauth.libs.mysql")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    // minimize() is intentionally not used: the JDBC driver is loaded reflectively through
    // java.sql.DriverManager/Class.forName, which static reachability analysis would strip.
}

tasks.named("build") {
    dependsOn(tasks.shadowJar)
}

tasks.register<xyz.jpenilla.runpaper.task.RunServer>("run118") {
    group = "run paper"
    description = "Runs a Paper 1.18.2 test server."
    minecraftVersion("1.18.2")
    runDirectory.set(rootProject.layout.projectDirectory.dir("run/run118"))
    javaLauncher.set(project.javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(17))
    })
    jvmArgs("-Dcom.mojang.eula.agree=true")
    args("--nogui")
    pluginJars.from(tasks.shadowJar.flatMap { it.archiveFile })
    dependsOn(tasks.shadowJar)
    doFirst {
        val dir = runDirectory.get().asFile
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val props = File(dir, "server.properties")
        if (!props.exists()) {
            props.writeText("online-mode=false\n")
        }
    }
}

tasks.register<xyz.jpenilla.runpaper.task.RunServer>("run121") {
    group = "run paper"
    description = "Runs a Paper 1.21.11 test server."
    minecraftVersion("1.21.11")
    runDirectory.set(rootProject.layout.projectDirectory.dir("run/run121"))
    jvmArgs("-Dcom.mojang.eula.agree=true")
    args("--nogui")
    pluginJars.from(tasks.shadowJar.flatMap { it.archiveFile })
    dependsOn(tasks.shadowJar)
    doFirst {
        val dir = runDirectory.get().asFile
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val props = File(dir, "server.properties")
        if (!props.exists()) {
            props.writeText("online-mode=false\n")
        }
    }
}

tasks.register<xyz.jpenilla.runpaper.task.RunServer>("run26") {
    group = "run paper"
    description = "Runs a Paper 26.1.2 test server."
    minecraftVersion("26.1.2")
    runDirectory.set(rootProject.layout.projectDirectory.dir("run/run26"))
    javaLauncher.set(project.javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(25))
    })
    jvmArgs("-Dcom.mojang.eula.agree=true")
    args("--nogui")
    pluginJars.from(tasks.shadowJar.flatMap { it.archiveFile })
    dependsOn(tasks.shadowJar)
    doFirst {
        val dir = runDirectory.get().asFile
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val props = File(dir, "server.properties")
        if (!props.exists()) {
            props.writeText("online-mode=false\n")
        }
    }
}


@file:Suppress("VulnerableLibrariesLocal")

import xyz.jpenilla.runpaper.task.RunServer
import xyz.jpenilla.runtask.service.DownloadsAPIService

plugins {
    java
    id("io.github.ben-manes.versions") version "0.67.0"
    id("xyz.jpenilla.run-paper") version "3.2.0" apply false
}

val paperVersions = mapOf(
    "1.21" to "1.21-R0.1-SNAPSHOT", // built against
    "1.21.1" to "1.21.1-R0.1-SNAPSHOT",
    "1.21.3" to "1.21.3-R0.1-SNAPSHOT",
    "1.21.4" to "1.21.4-R0.1-SNAPSHOT",
    "1.21.5" to "1.21.5-R0.1-SNAPSHOT",
    "1.21.6" to "1.21.6-R0.1-SNAPSHOT",
    "1.21.7" to "1.21.7-R0.1-SNAPSHOT",
    "1.21.8" to "1.21.8-R0.1-SNAPSHOT",
    "1.21.9" to "1.21.9-R0.1-SNAPSHOT",
    "1.21.10" to "1.21.10-R0.1-SNAPSHOT",
    "1.21.11" to "1.21.11-R0.1-SNAPSHOT", // manually tested 1.0-2.0
    "26.1.1" to "26.1.1.build.29-alpha",
    "26.1.2" to "26.1.2.build.74-stable",
    "26.2" to "26.2.build.135-stable",
    "26.3" to "26.3.build.278-stable",
    "26.4.1" to "26.4.1.build.94-beta", // manually tested 3.0+
)
val serverTestVersions = listOf("1.21.1", "26.4.1")

fun javaFor(paperVersion: String) = if (paperVersion.startsWith("1.21")) 21 else 25

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    val paperApi = "io.papermc.paper:paper-api:${paperVersions["1.21"]}"
    compileOnly(paperApi)
    compileOnly("org.jspecify:jspecify:1.0.1")
    implementation("io.github.openboatutils:protocol:0.5.3")

    testImplementation(paperApi)
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.46.0.0")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.test {
    exclude("**/servertest/**")
}

tasks.processResources {
    val version = project.version
    inputs.property("version", version)
    filesMatching("plugin.yml") { expand("version" to version) }
}

tasks.jar {
    from(configurations.runtimeClasspath.map { files -> files.map(::zipTree) }) { exclude("META-INF/**") }
}

val checkVersions = tasks.register("checkVersions") {
    group = "wake"
    description = "Compile against every supported Paper version"
}

paperVersions.forEach { (version, api) ->
    val javaVersion = javaFor(version)
    val classpath = configurations.create("paper$version") {
        extendsFrom(configurations.compileOnly.get(), configurations.implementation.get())
        attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, javaVersion)
        resolutionStrategy.eachDependency { if (requested.name == "paper-api") useVersion(api) }
    }
    val compile = tasks.register<JavaCompile>("compileAgainst$version") {
        description = "Compile against Paper $version"
        source(sourceSets.main.get().java)
        this.classpath = classpath
        destinationDirectory = layout.buildDirectory.dir("versions/$version")
        javaCompiler = javaToolchains.compilerFor(java.toolchain)
        options.release = javaVersion
    }
    checkVersions { dependsOn(compile) }

    tasks.register<RunServer>("run$version") {
        group = "wake"
        description = "Starts Paper $version with Wake in run/$version"
        minecraftVersion(version)
        runDirectory(file("run/$version"))
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(javaVersion) }
        pluginJars.from(tasks.jar)
        maxHeapSize = "6G"
        systemProperty("com.mojang.eula.agree", true)
    }
}

abstract class ServerTest : Test() {
    @get:Input
    abstract val paperVersion: Property<String>

    @get:Internal
    abstract val paper: Property<DownloadsAPIService>

    override fun executeTests() {
        systemProperty("paper", paper.get().resolveBuild(progressLoggerFactory, paperVersion.get(), DownloadsAPIService.Build.Latest))
        super.executeTests()
    }
}

val helperPlugin = tasks.register<Jar>("helperPlugin") {
    description = "Builds the server test helper plugin"
    archiveFileName = "helper.jar"
    destinationDirectory = layout.buildDirectory.dir("serverTest")
    from(sourceSets.test.map { it.output }) { include("**/HelperPlugin.class") }
    from("src/test/resources/servertest")
}

val serverTests = serverTestVersions.map { version ->
    tasks.register<ServerTest>("serverTest$version") {
        group = "verification"
        description = "Tests Wake on a real Paper $version server"
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        include("**/servertest/**")
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(javaFor(version)) }
        paperVersion = version
        paper = DownloadsAPIService.paper(project)
        val directory = layout.buildDirectory.dir("serverTest/$version")
        val plugins = files(tasks.jar, helperPlugin)
        inputs.files(plugins)
        outputs.upToDateWhen { false }
        systemProperty("directory", directory.get().asFile.path)
        systemProperty("junit.jupiter.execution.parallel.enabled", true)
        systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
        doFirst { systemProperty("plugins", plugins.asPath) }
    }
}

tasks.register("serverTest") {
    group = "verification"
    description = "Tests Wake on real servers with a fake client"
    dependsOn(serverTests)
}
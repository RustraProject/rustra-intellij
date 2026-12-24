import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    kotlin("jvm") version "2.4.20"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "org.rustraproject"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

kotlin { jvmToolchain(25) }

dependencies {
    intellijPlatform {
        testFramework(TestFrameworkType.Platform)
        val installed = providers.environmentVariable("RUSTRA_DEV_IDE").orNull
        if (installed == null) rustRover("2026.3.3") else local(installed)
    }
    implementation("com.google.code.gson:gson:2.13.2")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.13.4")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
        }
    }
}

tasks.processResources {
    from(files("LICENSE-MIT", "LICENSE-APACHE")) { into("META-INF") }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("rustra.fixture.path", tasks.compileTestJava.get().destinationDirectory.get().asFile.absolutePath)
    inputs.property("rustra.integration", providers.environmentVariable("RUSTRA_CLI").isPresent)
    if (providers.environmentVariable("RUSTRA_CLI").isPresent) outputs.upToDateWhen { false }
    testLogging { events("passed", "skipped", "failed") }
}

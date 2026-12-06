plugins {
    java
    application
}

group = "ua.kpi.comsys"
version = "1.0.0"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(libs.versions.java.get().toInt())
    }
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass = "ua.kpi.comsys.vthreads.PerformanceBenchmarkMain"
    applicationDefaultJvmArgs = listOf("-Xms512m", "-Xmx2g")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}

// Окрема задача для бенчмарку: ./gradlew benchmark --args="--requests=10000"
tasks.register<JavaExec>("benchmark") {
    group = "application"
    description = "Runs the 10 000-request load benchmark for all three approaches."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    jvmArgs = application.applicationDefaultJvmArgs.toList()
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

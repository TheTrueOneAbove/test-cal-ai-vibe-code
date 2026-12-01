import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.jvm)
}

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
  compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
  testImplementation(libs.junit)
  testImplementation(libs.org.json)
}

tasks.test {
  // optional: -Dgsr.vanillaTaau=/path/to/TAAU.Fragment.glsl to test against a real game shader
  systemProperty("gsr.vanillaTaau", System.getProperty("gsr.vanillaTaau") ?: "")
  // optional: end-to-end fixture for mod/test/run_e2e.sh
  systemProperty("dih.e2e.lib", System.getProperty("dih.e2e.lib") ?: "")
  systemProperty("dih.e2e.out", System.getProperty("dih.e2e.out") ?: "")
  testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Desktop command line patcher: build/libs/mcpe-gsr-cli.jar
tasks.register<Jar>("cliJar") {
  archiveFileName.set("mcpe-gsr-cli.jar")
  manifest { attributes["Main-Class"] = "com.mcpegsr.core.CliKt" }
  duplicatesStrategy = DuplicatesStrategy.EXCLUDE
  from(sourceSets.main.get().output)
  dependsOn(configurations.runtimeClasspath)
  from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } })
}

import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("java-library")
    id("com.gtnewhorizons.retrofuturagradle") version "2.0.10"
}

group = "io.github.codfish789.unilogin"
version = "1.0.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(8))
    }
}

minecraft {
    mcVersion.set("1.7.10")
    username.set("Developer")
    extraRunJvmArguments.add("-ea:${project.group}")
}

// Contract artifact name: UniLogin-<MOD version>-<MC version>-<loader>.jar
// RFG's `jar` task emits a `-dev` jar and `reobfJar` emits the production jar.
// The dev jar is kept out of build/libs so the ONLY deliverable there is the
// Universal Jar named exactly as the contract requires.
val modVersion = project.version.toString()
tasks.withType<AbstractArchiveTask>().configureEach {
    archiveBaseName.set("UniLogin-$modVersion-1.7.10-Forge")
    archiveVersion.set("")
}

tasks.named<Jar>("jar") {
    // development (obfuscated-names-remapped) jar, not a deliverable
    destinationDirectory.set(layout.buildDirectory.dir("devlibs"))
}

tasks.named("reobfJar") {
    // RFG's ReobfuscatedJar is loaded in the plugin class loader, so it cannot be
    // cast to Gradle's Jar type here; drive its DirectoryProperty reflectively.
    val getter = javaClass.methods.first { it.name == "getDestinationDirectory" && it.parameterCount == 0 }
    val dir = getter.invoke(this) as org.gradle.api.file.DirectoryProperty
    dir.set(project.layout.buildDirectory.dir("libs"))
}

tasks.named<ProcessResources>("processResources") {
    val v = project.version.toString()
    inputs.property("version", v)
    filesMatching("mcmod.info") {
        expand("modVersion" to v)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

repositories {
    mavenCentral()
}

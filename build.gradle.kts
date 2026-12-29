import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.jvm.tasks.Jar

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

repositories {
    mavenCentral()
}

// Dependencies packaged strictly inside the nested `unilogin-libs.jar` archive and loaded
// ONLY by UniLogin's isolated URLClassLoader (never polluting LaunchClassLoader).
val bundled: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    // Pure-Java BCrypt (ISC) + JDBC drivers (SQLite, H2 2.1.214 per RUNTIME, MySQL,
    // MariaDB, PostgreSQL). No SLF4J or unneeded transitive dependencies are bundled.
    bundled("org.mindrot:jbcrypt:0.4")
    bundled("org.xerial:sqlite-jdbc:3.46.1.3")
    bundled("com.h2database:h2:2.1.214")
    bundled("com.mysql:mysql-connector-j:8.0.33")
    bundled("org.mariadb.jdbc:mariadb-java-client:3.3.3")
    bundled("org.postgresql:postgresql:42.7.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mindrot:jbcrypt:0.4")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testImplementation("com.h2database:h2:2.1.214")
}

// ---------------------------------------------------------------------------
// Artifact naming: only the `jar` task's name is changed (NOT a global
// AbstractArchiveTask rule - that would rename RFG's internal mclauncher /
// recompiled_minecraft jars and break runServer; see scout-legacy report).
// RFG's `reobfJar` inherits baseName/version from `jar` by convention.
// The un-reobfuscated dev jar goes to build/devlibs so build/libs contains
// ONLY the contract-named Universal Jar.
// ---------------------------------------------------------------------------
val modVersion = project.version.toString()

val depsJar = tasks.register<Jar>("depsJar") {
    description = "Assemble isolated third-party library archive unilogin-libs.jar."
    archiveFileName.set("unilogin-libs.jar")
    destinationDirectory.set(layout.buildDirectory.dir("deps"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        bundled.files.map { zipTree(it) }
    }) {
        exclude("META-INF/MANIFEST.MF")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
        exclude("META-INF/versions/**")
        exclude("module-info.class")
        exclude("META-INF/LICENSE*", "META-INF/NOTICE*")
        exclude("LICENSE*", "NOTICE*", "README*", "INFO_BIN", "INFO_SRC")
        exclude("META-INF/maven/**")
        exclude("org/slf4j/**", "org/apache/commons/logging/**")
        exclude("com/sun/jna/**", "com/google/protobuf/**", "com/google/errorprone/**")
        exclude("waffle/**", "com/github/benmanes/**", "org/checkerframework/**")
    }
}

tasks.named<Jar>("jar") {
    dependsOn(depsJar)
    archiveBaseName.set("UniLogin-$modVersion-1.7.10-Forge")
    archiveVersion.set("")
    destinationDirectory.set(layout.buildDirectory.dir("devlibs"))
    manifest {
        attributes(
            "Implementation-Title" to "UniLogin",
            "Implementation-Version" to modVersion,
            "Implementation-Vendor" to "Codfish789",
            "UniLogin-Spec-Version" to "1.0",
            "UniLogin-Protocol-Version" to "1",
            "UniLogin-Schema-Version" to "1",
            "UniLogin-API-Version" to "1.0.0",
            "UniLogin-Bundled-Libraries" to "unilogin-libs.jar",
            "FMLCorePlugin" to "io.github.codfish789.unilogin.coremod.LoginGuardCoremod",
            "FMLCorePluginContainsFMLMod" to "true"
        )
    }
    from(depsJar.map { it.archiveFile })
    from("LICENSE")
    from("LICENSE") {
        into("META-INF")
    }
    from("THIRD_PARTY_NOTICES.md")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.named("reobfJar") {
    // RFG's ReobfuscatedJar lives in the plugin class loader and cannot be cast
    // to Gradle's Jar type here; drive its DirectoryProperty reflectively.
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

tasks.named<Test>("test") {
    useJUnit()
    // Tests use throw-away databases under build/test-db; never the real config dir.
    systemProperty("unilogin.test", "true")
    maxHeapSize = "1g"
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

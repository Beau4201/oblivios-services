// SPDX-License-Identifier: Apache-2.0
plugins { java }

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(21)) }
}

tasks.withType<JavaCompile>().configureEach {
    // The library builds later as an Android.bp java_library (ADR-318 (3)): no Java 21 API, no unread warning.
    options.release.set(17)
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

repositories { mavenCentral() }

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

// The jar is vendored into the OS build: the same sources give the same bytes.
tasks.jar {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The conversation pool and the writer bundles are not published before a release: they come from the private checkout
// beside this one and are never committed here. Without that checkout the library is built without them.
val privateContent = file("../../oblivios-foundation/tools/decoy-pool")
tasks.processResources {
    from(privateContent.resolve("pool")) {
        include("*.pool")
        into("org/oblivios/decoy/content/data/pool")
    }
    from(privateContent.resolve("later")) {
        include("*.pool", "time-words-*.txt")
        into("org/oblivios/decoy/content/data/later")
    }
    from(privateContent.resolve("bundles")) {
        include("*.bundle")
        into("org/oblivios/decoy/content/data/bundle")
    }
    // The pictures a decoy may save: the list that the content gate writes (ADR-380), one home, in the foundation.
    from(file("../../oblivios-foundation/tools/decoy-content")) {
        include("openimages_pool.tsv")
        rename("openimages_pool.tsv", "images.tsv")
        into("org/oblivios/decoy/content/data/saved")
    }
}

// The places of the threads that the pool left empty, for the writer's briefs (plan Task 27):
// ./gradlew :decoy-content-core:poolDemand --args="--seeds 2000 --pool <file> --out <tsv>"
tasks.register<JavaExec>("poolDemand") {
    description = "Writes the places of the threads the pool left empty, one row per kind of place (PoolDemand)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.oblivios.decoy.content.harness.PoolDemand")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// The phones of many plans as a parser lists them, for the hostile reading (plan Task 29):
// ./gradlew :decoy-content-core:renderDecoys --args="--seeds 20 --pool <file> --out <dir>"
tasks.register<JavaExec>("renderDecoys") {
    description = "Writes one rendered phone per seed over the persona classes (PhoneRenderer)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.oblivios.decoy.content.harness.PhoneRenderer")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// The checkers over many plans: ./gradlew :decoy-content-core:harness --args="--seeds 300 --pool <file> --out <tsv> [--audit]"
tasks.register<JavaExec>("harness") {
    description = "Runs both checkers of the decoy generator over many plans (PlanHarness)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.oblivios.decoy.content.harness.PlanHarness")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// What the plans hold per surface, for the comparison with a used phone (plan Task 14b, step 3):
// ./gradlew :decoy-content-core:planStats --args="--seeds 300 --pool <file> --out <tsv> [--bundles <file>]"
tasks.register<JavaExec>("planStats") {
    description = "Counts what the decoy plans hold per surface over many plans (PlanStats)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.oblivios.decoy.content.harness.PlanStats")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

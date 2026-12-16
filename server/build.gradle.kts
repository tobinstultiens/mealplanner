plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvmToolchain(17)
}

sqldelight {
    databases {
        create("Database") {
            packageName = "dev.tobins.mealplanner.server.db"
            // SQLite 3.35's grammar, for ALTER TABLE ... DROP COLUMN (36.sqm). The server runs the SQLite its driver
            // brings (sqlite-jdbc, far newer), so this changes what the files may say, not what runs them.
            dialect(libs.sqldelight.sqlite.dialect)
        }
    }
}

application {
    mainClass = "dev.tobins.mealplanner.server.ApplicationKt"
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.serialization.json)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.jgit)
    implementation(libs.kaml)
    implementation(libs.logback)

    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.client.mock)
    // The test's clock for the time limits of fetching a linked page (issue 537): no test sleeps.
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
    // Let PackRestMeasurementTest find a local checkout of the cooking repo and the NEVO file (neither is in CI).
    systemProperty("cookingRepo", providers.gradleProperty("cookingRepo").orElse(rootDir.resolve("../cooking").path).get())
    systemProperty("nevoCsv", providers.gradleProperty("nevoCsv").orElse(rootDir.resolve("data/nevo/NEVO2025_v9.0.csv").path).get())
    // A database with a night of offers for PlanningSuggestionsMeasurementTest, read only (none by default: it is skipped).
    systemProperty("offersDb", providers.gradleProperty("offersDb").orElse("").get())
}

// What the server says it runs (BuildInfo, GET /health): the commit (GITHUB_SHA in CI, else "dev") and the
// latest v* tag reachable from it without its "v" (else the mealplanner.version of gradle.properties, which
// is what a build without tags, such as a shallow CI checkout, reports).
val buildInfo = tasks.register<WriteProperties>("buildInfo") {
    val commit = providers.environmentVariable("GITHUB_SHA").orElse("dev")
    val fallback = providers.gradleProperty("mealplanner.version").orElse("dev")
    val version = providers.exec {
        commandLine("git", "describe", "--tags", "--match", "v*", "--abbrev=0")
        isIgnoreExitValue = true
    }.standardOutput.asText.zip(fallback) { tag, other -> tag.trim().removePrefix("v").ifEmpty { other } }
    destinationFile = layout.buildDirectory.file("generated/buildinfo/build-info.properties")
    property("commit", commit)
    property("version", version)
}

sourceSets.main {
    resources.srcDir(buildInfo.map { it.destinationFile.get().asFile.parentFile })
}

// The web client (composeApp's WebAssembly build) ships inside the server jar and is served at "/".
tasks.named<Jar>("shadowJar") {
    dependsOn(":composeApp:wasmJsBrowserDistribution")
    from(rootDir.resolve("composeApp/build/dist/wasmJs/productionExecutable")) {
        into("web")
    }
}

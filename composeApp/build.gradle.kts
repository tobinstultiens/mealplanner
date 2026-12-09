plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
    android {
        namespace = "dev.tobins.mealplanner.app"
        // API 37.1: the level is 37 with minor level 1 (see the toml).
        compileSdk { version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt() } }
        minSdk = libs.versions.android.minSdk.get().toInt()
        withHostTest { isIncludeAndroidResources = true }
        // The bundled typeface is a Compose resource, which the Android build packs as an asset.
        androidResources { enable = true }
    }
    // The web client: the same UI compiled to WebAssembly, served by the server.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("composeApp")
        browser {
            commonWebpackConfig { outputFileName = "composeApp.js" }
        }
        binaries.executable()
        // @JsFun and `external` are how the web code talks to the browser; say so once instead of in every file.
        compilerOptions { optIn.add("kotlin.js.ExperimentalWasmJsInterop") }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            // The bundled typeface (Inter), read as a resource on Android and in the browser.
            implementation(libs.compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.auth)
            implementation(libs.ktor.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
        // Screenshot tests: Compose rendered by Robolectric on the JVM (see README, "Screenshot tests").
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.robolectric)
            implementation(libs.roborazzi)
            implementation(libs.androidx.compose.ui.test.junit4)
            implementation(libs.androidx.compose.ui.test.manifest)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.activity.compose)
            // The product form's barcode scan (issue 356): the camera's preview and frames, read by ZXing's decoder.
            implementation(libs.androidx.camera.core)
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.lifecycle)
            implementation(libs.androidx.camera.view)
            implementation(libs.zxing.core)
            // The new-food form's photo of a nutrition table (issue 470): recognised on the phone by Tesseract, whose Dutch and English data are in the app's assets.
            implementation(libs.tesseract4android)
            // The weighings a smart scale put into Health Connect (issue 506), read only.
            implementation(libs.androidx.health.connect)
        }
    }
}

// Screenshot tests (src/androidHostTest): `recordScreenshots` rewrites the pictures in
// src/androidHostTest/screenshots; `verifyScreenshots` fails when one differs from its picture and
// leaves the new (`*_actual.png`) and a reference | difference | new picture (`*_compare.png`) in
// build/outputs/roborazzi. The normal `allTests` skips them: Robolectric's rendering is a slow
// extra that the test job doesn't need.
val screenshotTasks = setOf("recordScreenshots", "verifyScreenshots")
val requestedScreenshots = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }.filter { it in screenshotTasks }

/**
 * Shows the standard output of a test class that has a failed test, in the Gradle output (so also in CI's log), and
 * nothing of a class that passed: the screen tests print what the screen showed and what the server was asked when a
 * wait times out (issue 496). Gradle only reports a class's output with the class, so it is shown once the class is done.
 */
class FailedTestOutput : TestListener, TestOutputListener {
    private val output = mutableMapOf<String, StringBuilder>()
    private val failed = mutableSetOf<String>()

    override fun onOutput(test: TestDescriptor, event: TestOutputEvent) {
        output.getOrPut(test.className ?: test.name) { StringBuilder() }.append(event.message)
    }

    override fun afterTest(test: TestDescriptor, result: TestResult) {
        if (result.resultType == TestResult.ResultType.FAILURE) failed += test.className.orEmpty()
    }

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        val name = suite.className ?: suite.name
        val text = output.remove(name)
        if (name in failed && !text.isNullOrBlank()) {
            println("Output of $name:")
            println(text.toString().trimEnd().prependIndent("    "))
        }
    }

    override fun beforeSuite(suite: TestDescriptor) {}

    override fun beforeTest(test: TestDescriptor) {}
}

tasks.withType<Test>().configureEach {
    if (name != "testAndroidHostTest") return@configureEach
    filter { if (requestedScreenshots.isEmpty()) excludeTestsMatching("*ScreenshotTest") else includeTestsMatching("*ScreenshotTest") }
    // The pictures are files Gradle doesn't track, so a run must never be skipped or taken from the cache.
    if (requestedScreenshots.isNotEmpty()) {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
    FailedTestOutput().also {
        addTestListener(it)
        addTestOutputListener(it)
    }
    systemProperty("roborazzi.test.record", "recordScreenshots" in requestedScreenshots)
    systemProperty("roborazzi.test.verify", "verifyScreenshots" in requestedScreenshots)
}

screenshotTasks.forEach { task ->
    tasks.register(task) {
        group = "verification"
        description = if (task == "recordScreenshots") {
            "Renders the screens and saves the pictures as the new references."
        } else {
            "Renders the screens and fails when one differs from its reference picture."
        }
        dependsOn("testAndroidHostTest")
    }
}

// The typeface lies in src/commonMain/composeResources/font; the generated `Res` lies in the app's root package, which every feature may use.
compose.resources {
    packageOfResClass = "dev.tobins.mealplanner.app"
    generateResClass = always
}

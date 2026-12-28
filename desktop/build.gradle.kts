import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

val appVersion = "2.0.0"

// Platform-independent logic and Compose helpers are compiled from the Android module, not copied.
val shared = listOf(
    "Domain.kt", "Generation.kt", "Provider.kt", "Formats.kt", "PromptTools.kt", "TemplateVariables.kt",
    "MasterPrompt.kt", "Assistant.kt", "UiText.kt", "UiComponents.kt", "AppBlueprint.kt", "AppBuilderUi.kt",
    "GitHub.kt", "RepoMap.kt", "RepoTask.kt", "RepoWorkbench.kt", "RepoUi.kt", "SimpleUi.kt",
    "TextAnalysis.kt", "PromptRecipes.kt", "PromptDoc.kt", "LocalEngine.kt", "PromptDoctor.kt", "ResultCheck.kt",
    "HelpTopics.kt", "GuideUi.kt", "GuideScreens.kt", "StudioUi.kt"
).map { "app/promptforge/studio/$it" }
val sharedTests = listOf(
    // RegressionTest stays Android-only: it covers the Android view model.
    "AssistantTest.kt", "FormatsTest.kt", "GenerationTest.kt", "PromptToolsTest.kt", "ProviderTest.kt",
    "TemplateVariablesTest.kt", "BuilderTest.kt", "GitHubTest.kt", "RepoMapTest.kt", "RepoTaskTest.kt", "SimplifyTest.kt", "RepoWorkbenchTest.kt",
    "LocalEngineTest.kt", "EngineEdgeTest.kt", "PromptDoctorTest.kt", "ResultCheckTest.kt"
).map { "app/promptforge/studio/$it" }

sourceSets {
    main {
        kotlin.srcDir("../app/src/main/java")
        kotlin.include(shared + "app/promptforge/desktop/**")
    }
    test {
        kotlin.srcDir("../app/src/test/java")
        kotlin.include(sharedTests + "app/promptforge/desktop/**")
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("org.snakeyaml:snakeyaml-engine:2.10")
    // Windows DPAPI keeps the provider key bound to the signed-in Windows user.
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    testImplementation(compose.desktop.uiTestJUnit4)
}

compose.desktop {
    application {
        mainClass = "app.promptforge.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "PromptForge AI"
            packageVersion = appVersion
            description = "Prompt studio with OpenRouter"
            vendor = "Artik-HP"
            modules("java.net.http", "jdk.crypto.ec", "jdk.charsets", "jdk.localedata", "jdk.unsupported", "java.naming")
            windows {
                menu = true
                shortcut = true
                perUserInstall = true
                menuGroup = "PromptForge AI"
                upgradeUuid = "a815e721-1ba0-4321-ad97-06e76999f5d6"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}

// Portable build: the app folder with PromptForge AI.exe, zipped into dist.
tasks.register<Zip>("exportWindowsZip") {
    dependsOn("createDistributable")
    from(layout.buildDirectory.dir("compose/binaries/main/app"))
    archiveFileName.set("PromptForge-AI-Windows-v$appVersion.zip")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("dist"))
}

tasks.register<Copy>("exportWindowsMsi") {
    dependsOn("packageMsi")
    from(layout.buildDirectory.dir("compose/binaries/main/msi"))
    into(rootProject.layout.projectDirectory.dir("dist"))
    rename { "PromptForge-AI-Windows-v$appVersion.msi" }
}

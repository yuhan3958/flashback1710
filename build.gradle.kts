
import org.gradle.plugins.ide.idea.model.IdeaModel
import org.jetbrains.gradle.ext.Gradle
import org.jetbrains.gradle.ext.ProjectSettings
import org.jetbrains.gradle.ext.RunConfigurationContainer

plugins {
    id("com.gtnewhorizons.gtnhconvention")
    kotlin("jvm")
}

// Match IntelliJ's linked project paths when GTNH generates Gradle run configurations.
val ideaProject = the<IdeaModel>().project as ExtensionAware
val ideaSettings = ideaProject.the<ProjectSettings>() as ExtensionAware
ideaSettings.the<RunConfigurationContainer>().withType<Gradle>().configureEach {
    projectPath = projectPath?.replace('\\', '/')
}

kotlin {
    compilerOptions {
        jvmTarget.set(
            org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8
        )
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(
        "com.github.GTNewHorizons:ModularUI2:2.3.89-1.7.10:dev"
    )
    testImplementation(kotlin("test"))
}

tasks.test {
    // The plain JVM loads ModularUI's optional interfaces without Forge's class transformers.
    // Reuse the APIs selected by ModularUI and GTNHLib without adding them to the mod runtime.
    classpath += sourceSets.main.get().compileClasspath
}

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import org.gradle.work.DisableCachingByDefault

plugins {
    id("com.android.application") version "9.2.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10"
    id("com.google.devtools.ksp") version "2.3.6"
}

val versionSeries = "0.5"

@DisableCachingByDefault(because = "Allocates a local build number when packaging the app")
abstract class WriteBuildNumber : DefaultTask() {
    @get:Internal abstract val counterFile: RegularFileProperty
    @get:Input abstract val increment: Property<Boolean>
    @get:OutputFile abstract val numberFile: RegularFileProperty

    @TaskAction
    fun writeNumber() {
        val counter = counterFile.get().asFile.toPath()
        val lockFile = counter.resolveSibling("${counter.fileName}.lock")
        val number = FileChannel.open(lockFile, CREATE, WRITE).use { channel ->
            channel.lock().use {
                val previous = if (Files.exists(counter)) Files.readString(counter).trim().toInt() else 0
                val maxBuildNumber = 2_100_000_000 - 1
                check(previous in 0..maxBuildNumber) { "Invalid build number in $counter: $previous" }
                if (increment.get()) {
                    check(previous < maxBuildNumber) { "Android versionCode limit reached" }
                    val next = previous + 1
                    val temporary = Files.createTempFile(counter.parent, "${counter.fileName}.", ".tmp")
                    try {
                        Files.writeString(temporary, "$next\n")
                        Files.move(temporary, counter, ATOMIC_MOVE, REPLACE_EXISTING)
                    } finally {
                        Files.deleteIfExists(temporary)
                    }
                    next
                } else {
                    previous
                }
            }
        }
        numberFile.get().asFile.writeText("$number\n")
    }
}

val incrementBuildNumber = objects.property<Boolean>().convention(false)
val writeBuildNumber = tasks.register<WriteBuildNumber>("writeBuildNumber") {
    counterFile.set(rootProject.layout.projectDirectory.file(".build-number"))
    increment.set(incrementBuildNumber)
    numberFile.set(layout.buildDirectory.file("generated/version/build-number.txt"))
    outputs.upToDateWhen { false }
}
val buildNumber = writeBuildNumber.flatMap { it.numberFile }.map { it.asFile.readText().trim().toInt() }
val packagingTasks = mutableSetOf<String>()

android {
    namespace = "dev.outofmilk.lists"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.buyagain.lists"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "$versionSeries.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    bundle { language { enableSplit = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents.onVariants { variant ->
    val series = versionSeries
    val suffix = variant.name.replaceFirstChar { it.uppercaseChar() }
    packagingTasks += "$path:package$suffix"
    packagingTasks += "$path:package${suffix}Bundle"
    variant.outputs.forEach { output ->
        val apkBaseName = output.outputFileName.get().removeSuffix(".apk")
        output.versionName.set(buildNumber.map { "$series.$it" })
        output.versionCode.set(buildNumber.map { it + 1 })
        output.outputFileName.set(output.versionName.map { "${apkBaseName}_v$it.apk" })
    }
}

gradle.taskGraph.whenReady {
    incrementBuildNumber.set(packagingTasks.any(::hasTask))
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("com.google.code.gson:gson:2.11.0") {
        exclude(group = "com.google.errorprone", module = "error_prone_annotations")
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

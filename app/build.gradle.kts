import java.net.URI
import java.security.MessageDigest
plugins {
    id("com.android.application") version "8.9.1"
    id("org.jetbrains.kotlin.android") version "2.1.10"
}
android {
    namespace = "com.mysuccessai.voice"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.mysuccessai.voice.preview"
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = "3.4.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("com.google.mediapipe:tasks-genai:0.10.35")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}

// Keep the 40 MB speech model out of version control. The APK is self-contained.
val speechAssets = layout.buildDirectory.dir("generated/wakeAssets")
val prepareWakeModel = tasks.register("prepareWakeModel") {
    val model = speechAssets.map { it.file("wake.zip") }
    val checksum = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"
    inputs.property("modelSha256", checksum)
    outputs.file(model)
    doLast {
        val file = model.get().asFile
        file.parentFile.mkdirs()
        fun valid() = file.isFile && MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) } == checksum
        if (!valid()) {
            URI("https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip").toURL().openStream()
                .use { source -> file.outputStream().use { source.copyTo(it) } }
        }
        check(valid()) { "Unexpected Vosk model checksum" }
    }
}
android.sourceSets.getByName("main").assets.srcDir(speechAssets)
tasks.named("preBuild").configure { dependsOn(prepareWakeModel) }

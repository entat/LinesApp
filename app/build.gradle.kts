import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.lines.app"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.lines.app"
        minSdk = 31
        targetSdk = 35
        versionCode = 14
        versionName = "1.13"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}

// Launcher icon: the artwork is stored as Base64 text in app/icon/ (like the
// bundled fonts) and decoded into generated resources at build time, so the
// repository stays text-only.
val generatedIconRes = layout.buildDirectory.dir("generated/iconRes").get().asFile
val decodeLauncherIcon by tasks.registering {
    val fullB64 = layout.projectDirectory.file("icon/icon_full.png.b64")
    val fgB64 = layout.projectDirectory.file("icon/icon_fg.png.b64")
    inputs.files(fullB64, fgB64)
    outputs.dir(generatedIconRes)
    doLast {
        fun decode(file: org.gradle.api.file.RegularFile): BufferedImage {
            val bytes = Base64.getMimeDecoder()
                .decode(file.asFile.readText())
            return ImageIO.read(ByteArrayInputStream(bytes))
        }
        fun scaled(src: BufferedImage, size: Int, circle: Boolean):
                BufferedImage {
            val out = BufferedImage(
                size, size, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON)
            if (circle) g.clip = Ellipse2D.Float(
                0f, 0f, size.toFloat(), size.toFloat())
            g.drawImage(src, 0, 0, size, size, null)
            g.dispose()
            return out
        }
        val root = generatedIconRes
        val full = decode(fullB64)
        val densities = mapOf(
            "mdpi" to 48, "hdpi" to 72, "xhdpi" to 96,
            "xxhdpi" to 144, "xxxhdpi" to 192)
        for ((density, size) in densities) {
            val dir = File(root, "mipmap-$density").apply { mkdirs() }
            ImageIO.write(scaled(full, size, false), "png",
                File(dir, "ic_launcher_img.png"))
            ImageIO.write(scaled(full, size, true), "png",
                File(dir, "ic_launcher_img_round.png"))
        }
        val drawableDir = File(root, "drawable-nodpi").apply { mkdirs() }
        ImageIO.write(decode(fgB64), "png",
            File(drawableDir, "ic_launcher_foreground_img.png"))
    }
}
android.sourceSets.getByName("main").res.srcDir(generatedIconRes)
tasks.named("preBuild").configure { dependsOn(decodeLauncherIcon) }

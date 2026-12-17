import java.util.Properties

plugins {
    id("com.android.application")
}

// Optional release signing. keystore.properties is git-ignored and never committed:
//   storeFile=/absolute/path/harbour.jks
//   storePassword=…
//   keyAlias=harbour
//   keyPassword=…
val signing = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

android {
    namespace = "dev.harbour.client"
    compileSdk = 36
    defaultConfig {
        // New identity for 1.0: installs beside the 0.3 and 0.4 test builds instead of clashing with their keys.
        applicationId = "dev.harbour.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.0"
    }
    signingConfigs {
        if (signing != null) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug { isDebuggable = false }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    // AGP's built-in Kotlin compiler uses this JVM target, even when Gradle runs on a newer JDK.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

androidComponents {
    beforeVariants { variant -> variant.dependenciesInfo.includeInApk = false }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// Only the optional Android screen checks need Robolectric and its simulated OS.
if (providers.gradleProperty("screenChecks").isPresent) {
    android.sourceSets.getByName("test").kotlin.directories.add("src/screenTest/kotlin")
    android.testOptions.unitTests.isIncludeAndroidResources = true
    dependencies { testImplementation("org.robolectric:robolectric:4.18.1") }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1280m"
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
}

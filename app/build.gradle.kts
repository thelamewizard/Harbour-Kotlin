plugins {
    id("com.android.application")
}

android {
    namespace = "dev.harbour.client"
    compileSdk = 36
    defaultConfig {
        // Keep the working 0.3 installation, its data and its signing identity separate.
        applicationId = "dev.harbour.client.preview"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.4"
    }
    buildTypes {
        debug { isDebuggable = false }
    }
    // AGP's built-in Kotlin compiler uses this JVM target, even when Gradle runs on JDK 27.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("debug")) { variant ->
        variant.dependenciesInfo.includeInApk = false
    }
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

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val readiumTrial = providers.gradleProperty("readiumTrial").isPresent

android {
    namespace = "com.nore07.quietreader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nore07.quietreader"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.7.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev" }
        create("qa") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".qa"
            matchingFallbacks += "debug"
        }
    }
    testBuildType = "qa"
    // Run the same instrumented flows locally before requesting another device install.
    sourceSets.getByName("testQa").java.srcDir("src/androidTest/java")
    sourceSets.getByName("androidTest").java.srcDirs("src/deviceTest/java", "src/test/java")
    if (readiumTrial) {
        sourceSets.getByName("qa") {
            manifest.srcFile("../readium-trial/AndroidManifest.xml")
            java.srcDir("../readium-trial/main")
        }
        sourceSets.getByName("androidTest").java.srcDir("../readium-trial/test")
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "1024m"
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = readiumTrial
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = true }
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    if (readiumTrial) {
        coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
        add("qaImplementation", "androidx.fragment:fragment-ktx:1.8.8")
        add("qaImplementation", "org.readium.kotlin-toolkit:readium-streamer:3.1.2")
        add("qaImplementation", "org.readium.kotlin-toolkit:readium-navigator:3.1.2")
    }
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jsoup:jsoup:1.24.1")

    testImplementation("junit:junit:4.13.2")
    add("testQaImplementation", "org.robolectric:robolectric:4.15.1")
    add("testQaImplementation", platform("androidx.compose:compose-bom:2025.06.01"))
    add("testQaImplementation", "androidx.compose.ui:ui-test-junit4")
    add("testQaImplementation", "androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

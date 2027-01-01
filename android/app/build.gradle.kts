plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.longhangoc.nextpult"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.longhangoc.nextpult"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-messaging")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213") // android.jar only stubs org.json in unit tests
}

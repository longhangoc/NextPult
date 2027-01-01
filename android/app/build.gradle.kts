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
        versionCode = 3
        versionName = "0.3"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.3")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213") // android.jar only stubs org.json in unit tests
}

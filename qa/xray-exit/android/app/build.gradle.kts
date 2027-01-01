plugins { id("com.android.application") }
android {
    namespace = "app.noraproxy.xrayexitqa"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.noraproxy.xrayexitqa"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters.add("x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}
dependencies {
    implementation(files("libs/libv2ray.aar"))
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
}

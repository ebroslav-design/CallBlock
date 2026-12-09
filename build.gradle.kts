plugins {
    id("com.android.application") version "8.2.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.22" apply false
}
android {
    namespace = "com.example.callblocker"
    compileSdk = 34

    // ... (твой код)

    lint {
        abortOnError = false
    }
}

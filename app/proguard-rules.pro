# Kotlin coroutines
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# myTarget
-keep class com.my.target.** { *; }
-dontwarn com.my.target.**

# RuStore Billing
-keep class ru.rustore.sdk.billingclient.** { *; }
-dontwarn ru.rustore.sdk.billingclient.**

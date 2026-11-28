# Pocket IDE ProGuard rules.
# Release builds currently ship without R8 (see ROADMAP.md), but the rules are kept
# correct so that enabling minification later does not break Git or serialization.

# JGit uses reflection and ServiceLoader-based transports.
-keep class org.eclipse.jgit.** { *; }
-keep class org.slf4j.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.apache.http.**

# Kotlin serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.pocketide.**$$serializer { *; }
-keepclasseswithmembers class com.pocketide.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Sora Editor keeps language modules loaded by scope name.
-keep class io.github.rosemoe.sora.** { *; }
-dontwarn io.github.rosemoe.sora.**

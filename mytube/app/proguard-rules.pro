# ---- NewPipeExtractor ----
# The extractor parses YouTube with reflection-free code, but Rhino (used to run YouTube's
# player JavaScript for signature / throttling deobfuscation) relies on reflection.
# Keeping the whole extractor is the safest option: it is small and breaks are hard to debug.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class com.grack.nanojson.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.annotation.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn org.slf4j.**

# ---- App ----
# Navigation routes are serialized by kotlinx.serialization.
-keep @kotlinx.serialization.Serializable class com.mytube.app.** { *; }
-keepclassmembers class com.mytube.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep line numbers for readable crash logs.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Protocol buffers (lite) used by NewPipeExtractor: fields are read reflectively.
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-dontwarn com.google.protobuf.**

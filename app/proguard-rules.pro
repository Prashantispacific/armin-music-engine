# Keep JNI native methods in BlissAudioAnalyzer
-keepclasseswithmembernames,includedescriptorclasses class com.armin.music.data.audio.BlissAudioAnalyzer {
    native <methods>;
}

# Rules for NewPipeExtractor (Rhino JS engine)
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

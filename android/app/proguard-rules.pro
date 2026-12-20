# --- UniFFI-Bindings (JNA) -------------------------------------------------
# The bindings are loaded reflectively via com.sun.jna.Native.load(); the
# generated Library interface, Structure fields and Callback interfaces are
# looked up by name. Keep the whole package untouched.
-keep class uniffi.drift_core.** { *; }

# --- JNI / native methods --------------------------------------------------
# Native method names and their declaring classes must never be renamed.
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keepclasseswithmembernames class com.alaaalali.drift.** { native <methods>; }

# --- JNA -------------------------------------------------------------------
# JNA itself is reached through reflection (library proxy, Structure fields).
-keep class com.sun.jna.** { *; }
-dontwarn java.awt.**

# --- Kotlin metadata -------------------------------------------------------
# Keep the metadata annotation readable for tools and libraries.
-keep class kotlin.Metadata { *; }

# --- Attributes ------------------------------------------------------------
# Signature: generic return/parameter types of kept classes and methods.
# Annotations: Kotlin metadata, Structure.FieldOrder and similar runtime
# annotations (AnnotationDefault for annotation members).
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes RuntimeInvisibleAnnotations, RuntimeInvisibleParameterAnnotations
-keepattributes AnnotationDefault

# Keep the @Structure.FieldOrder values intact: field names are referenced
# as strings by JNA.
-keepclassmembers class * extends com.sun.jna.Structure {
    <fields>;
    <init>();
}

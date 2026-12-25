# The libraries used here ship their own rules. Readable names make crash reports useful, and size isn't a concern.
-dontobfuscate

# The receipt reader's native code and its settings messages look classes and fields up by name, which shrinking can't see.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.libraries.vision.** { *; }

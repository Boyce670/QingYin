# Scheme ZIPs use enum names as stable identifiers across app versions.
-keepclassmembers enum com.boyce.guangjian.grading.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# JNI calls the MediaPipe framework by binary name. Protobuf Lite builds schemas
# using the generated field names, including message types passed by native code.
-keep,allowshrinking class com.google.mediapipe.framework.** { *; }
-keep class com.google.mediapipe.tasks.core.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class com.google.protobuf.** { *; }

# FluentLogger.forEnclosingClass() inspects its own stack frames during Graph initialization.
-keep class com.google.common.flogger.** { *; }

# Native graph output dispatch resolves the SAM method on generated TaskRunner lambdas.
-keep interface com.google.mediapipe.framework.PacketCallback { *; }
-keep interface com.google.mediapipe.framework.PacketListCallback { *; }
-keepclassmembers class * implements com.google.mediapipe.framework.PacketListCallback {
    public void process(java.util.List);
}
-keepclassmembers class * implements com.google.mediapipe.framework.PacketCallback {
    public void process(com.google.mediapipe.framework.Packet);
}

# The LibRaw bridge uses standard JNI symbol lookup.
-keep class com.boyce.guangjian.grading.RawDecoder { native <methods>; }
-keep class com.boyce.guangjian.grading.StackEngine { native <methods>; }

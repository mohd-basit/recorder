# transcribe.c finds these by name through JNI (GetMethodID), so the release
# build's shrinker must not rename or remove them.
-keep class com.local.recorder.Whisper { *; }
-keep interface com.local.recorder.Whisper$Listener { *; }
-keepclassmembers class * implements com.local.recorder.Whisper$Listener {
    void onProgress(int);
    void onSegment(long, long, java.lang.String);
}

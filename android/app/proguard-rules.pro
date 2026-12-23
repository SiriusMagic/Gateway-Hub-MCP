# JNI entry points in lucia_llama.cpp.
-keep class com.zirakusa.gatewayhub.assistant.local.NativeLlama { native <methods>; }
-keep class com.zirakusa.gatewayhub.assistant.NativeWhisper { native <methods>; }
# Only C++ calls these (lucia_whisper.cpp GetMethodID): without them file transcription crashed Arka.
-keep interface com.zirakusa.gatewayhub.assistant.NativeWhisper$SegmentListener { *; }
-keepclassmembers class * implements com.zirakusa.gatewayhub.assistant.NativeWhisper$SegmentListener {
    public void segment(byte[], long, long);
    public void progress(int);
}

# Looked up by name via FindClass / GetStaticMethodID in native/android.cpp.
-keep class com.tyranor.runtime.wolf.TextCodec { public static <methods>; }
-keep class com.tyranor.runtime.wolf.CaptionRaster { public static <methods>; }
-keepclasseswithmembernames,includedescriptorclasses class com.tyranor.runtime.wolf.GameView {
    native <methods>;
}
-checkdiscard class com.tyranor.runtime.wolf.DebugReplay { *; }

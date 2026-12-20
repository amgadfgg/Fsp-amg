-keepattributes JavascriptInterface
-keepattributes *Annotation*
-keep class com.fsphannover.studio.MainActivity$AndroidNativeBridge { *; }
-keepclassmembers class com.fsphannover.studio.MainActivity$AndroidNativeBridge {
    @android.webkit.JavascriptInterface <methods>;
}

-keepattributes *Annotation*
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

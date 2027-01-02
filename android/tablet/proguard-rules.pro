# Keep WebView @JavascriptInterface bridge methods (MainActivity$Bridge)
-keepattributes RuntimeVisibleAnnotations
-keep class com.crescendotime.attendancetime.server.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

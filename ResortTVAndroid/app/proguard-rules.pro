# Keep WebView & AndroidX WebKit classes for Release TV APK builds
-keep class androidx.webkit.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# WebView optimization
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep WebViewClient/WebChromeClient subclasses
-keep class city.bengaluru.mapviewer.MapActivity$MapClient { *; }
-keep class city.bengaluru.mapviewer.MapActivity$MapChrome { *; }
-keep class city.bengaluru.mapviewer.MapActivity$PendingLocation { *; }

# Location settings activity
-keep class city.bengaluru.mapviewer.MapLocationSettingsActivity { *; }

# Prevent R8 from stripping resource references
-keepclassmembers class **.R$* {
    public static <fields>;
}
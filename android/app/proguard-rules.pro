# لا يوجد تقليص (minify) في نسخة debug.
# إن فُعّل R8 لاحقاً، أبقِ واجهة JavaScript المستخدمة من WebView:
-keepclassmembers class com.masjedalnuman.bukhari.DownloadBridge {
    @android.webkit.JavascriptInterface <methods>;
}

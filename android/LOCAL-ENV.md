# بيئة Android المحلية

تم تثبيت الأدوات التالية على هذا الجهاز داخل `C:\Android` (بدون تعديل PATH النظامي):

| الأداة | المسار |
|---|---|
| JDK 17 (Microsoft OpenJDK) | `C:\Android\jdk17` |
| Android SDK | `C:\Android\sdk` |
| platform-tools / adb | `C:\Android\sdk\platform-tools\adb.exe` |
| build-tools 35.0.0 | `C:\Android\sdk\build-tools\35.0.0` |
| platform Android 35 | `C:\Android\sdk\platforms\android-35` |
| Gradle 8.9 | `C:\Android\gradle-8.9` |
| المحاكي | `C:\Android\sdk\emulator\emulator.exe` |
| صورة النظام | `C:\Android\sdk\system-images\android-35\default\x86_64` |
| AVD | `bukhari35` (Android 15، Pixel 6، 1080×2400) |
| سكربت البيئة | `C:\Android\env.ps1` |

## تشغيل البيئة في PowerShell

```powershell
. C:\Android\env.ps1
```

## تشغيل المحاكي

```powershell
Start-BukhariEmulator
# أو يدوياً:
& "C:\Android\sdk\emulator\emulator.exe" -avd bukhari35
```

## فحص الاتصال

```powershell
adb devices
adb shell getprop sys.boot_completed
```

## بناء APK محلياً

```powershell
. C:\Android\env.ps1
cd C:\web\no3man\bukhari\android
gradle assembleDebug
```

> ملاحظة: Google Maven وMaven Central قد يكونان محجوبين من شبكة هذا الجهاز. البناء المحلي الناجح استخدم مرايا Aliyun/Tencent في نسخة مؤقتة من المشروع. ملف `settings.gradle` الأصلي لا يحتوي المرايا حتى لا يتأثر بناء GitHub Actions.
>
> الناتج: `android\app\build\outputs\apk\debug\app-debug.apk`.

## اختبار التطبيق

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.masjedalnuman.bukhari/.MainActivity
adb shell screencap -p /sdcard/app.png
adb pull /sdcard/app.png
```

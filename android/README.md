# تطبيق Android — مجلس البخاري

غلاف Android أصلي (WebView wrapper) لموقع **مجلس رواية صحيح البخاري**:

- الموقع الحي: <https://masjed-alnuman.github.io/saheh-albukhari/>
- المستودع: <https://github.com/masjed-alnuman/saheh-albukhari>

التطبيق **لا ينسخ** الموقع ولا يضيف backend جديداً. يفتح نفس الصفحة الحية داخل WebView،
فتستخدم تلقائياً نفس Google Sheet / Google Drive ونفس مفتاح الإدارة وبيانات الحضور عبر
نفس Google Apps Script. أي تحديث يُنشر على الموقع يظهر في التطبيق مباشرة.

> التطبيق غلاف عرض فقط لموقع الحضور **المخصص للإدارة**: لا كاميرا، ولا ماسح QR،
> ولا تسجيل ذاتي. الإصدار الحالي **1.0.1** (`versionCode 2`).

> هذا المجلد مستقل تماماً عن `index.html` و`apps-script-Bukhari.gs`. لا تعدّل ملفات
> الموقع من أجل التطبيق.

---

## البنية

```text
android/
├── build.gradle                  إصدار AGP 8.7.3
├── settings.gradle
├── gradle.properties
├── tools/generate_icons.py       توليد الأيقونات من logo.jpg
└── app/
    ├── build.gradle              compileSdk 35 / minSdk 24 / targetSdk 35
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/masjedalnuman/bukhari/
        │   ├── MainActivity.java     WebView + الرجوع + منتقي الملفات
        │   └── DownloadBridge.java   حفظ Excel/CSV/JSON/PNG + حقن JS
        └── res/                       التخطيطات، الثيم الداكن، النصوص العربية، الأيقونات
```

---

## البناء عبر GitHub Actions (الطريقة المعتمدة)

الجهاز المحلي لا يحتاج Java أو Android SDK.

1. ارفع التغييرات إلى فرع `main` (أو شغّل الـ workflow يدوياً):
   - من GitHub: **Actions** ← **Build APK** ← **Run workflow**.
   - أو تلقائياً عند أي push يمسّ `android/**` أو ملف الـ workflow.
2. انتظر انتهاء المهمة `Build debug APK` (عادة 3–6 دقائق أول مرة).
3. من صفحة التشغيل، نزّل الـ artifact:
   **`bukhari-attendance-debug`** (ملف ZIP داخله `app-debug.apk`).
4. ثبّت الـ APK على الجهاز (انظر أدناه).

### ماذا يفعل الـ workflow؟

| الخطوة | التفصيل |
|---|---|
| `actions/checkout@v4` | جلب المستودع |
| `actions/setup-java@v4` | Temurin JDK 17 |
| `android-actions/setup-android@v3` | تجهيز Android SDK |
| `sdkmanager` | `platforms;android-35` + `build-tools;35.0.0` |
| `gradle/actions/setup-gradle@v4` | Gradle 8.9 (بدون wrapper) |
| `gradle assembleDebug` | بناء APK داخل `android/` |
| `actions/upload-artifact@v4` | رفع `app-debug.apk` باسم `bukhari-attendance-debug` |

لا حاجة إلى `local.properties` في CI؛ `setup-android` يضبط `ANDROID_HOME`.

---

## البناء محلياً (اختياري)

المتطلبات:

- JDK 17
- Android SDK Platform 35 + Build-Tools 35.0.0
- Gradle 8.9 (أو أنشئ wrapper: `gradle wrapper --gradle-version 8.9`)

```bash
cd android
# أنشئ local.properties إن لم يكن موجوداً:
#   Windows: sdk.dir=C\:\\Users\\<user>\\AppData\\Local\\Android\\Sdk
#   Linux/macOS: sdk.dir=/path/to/Android/Sdk
gradle assembleDebug
```

الناتج: `android/app/build/outputs/apk/debug/app-debug.apk`.

---

## التثبيت على الجهاز

1. انقل `app-debug.apk` إلى الهاتف (أو نزّله مباشرة).
2. افتح الملف، واسمح بـ «تثبيت تطبيقات من مصادر غير معروفة» لمدير الملفات/المتصفح
   الذي تفتح منه (الإعداد يختلف بين Samsung/Xiaomi وغيرها).
3. ثبّت وافتح **مجلس البخاري**.

> APK الـ debug موقّع بمفتاح debug، لذا قد يطلب النظام إزالة نسخة سابقة موقّعة
> بمفتاح مختلف قبل التثبيت. هذا طبيعي.

---

## الصلاحيات

| الصلاحية | لماذا |
|---|---|
| `INTERNET` | تحميل الموقع الحي ومزامنة Apps Script |
| `ACCESS_NETWORK_STATE` | معرفة توفر الشبكة (اختياري لكنه مفيد) |

- لا توجد صلاحية `CAMERA` ولا ماسح QR: الموقع الحالي (4.0.0) للإدارة فقط وبلا رموز QR.
- لا يتجاوز التطبيق طلبات صلاحيات WebView (`onPermissionRequest` غير معرّف)، وأي طلب
  كاميرا/ميكروفون من صفحة ويب يُرفض تلقائياً.
- لا توجد صلاحيات تخزين خطرة: الحفظ على Android 10+ عبر MediaStore، وعلى Android 7–9
  داخل مجلد التطبيق الخاص ثم ورقة مشاركة النظام.
- `usesCleartextTraffic=false`، وأخطاء SSL تُلغى ولا تُتجاوز أبداً.

---

## ما يعمل

- فتح الموقع الحي داخل WebView مع JavaScript وDOM Storage وIndexedDB/WebSQL وcache
  ووسائط، وUser-Agent إضافي `BukhariAndroid/1.0`.
- فتح القفل بمفتاح الإدارة، وقراءة/كتابة نفس Google Sheet عبر Apps Script.
- روابط نفس النطاق تبقى داخل التطبيق؛ الروابط الخارجية تُفتح في المتصفح.
- زر الرجوع: خطوة للخلف داخل WebView، ثم إغلاق التطبيق.
- سحب للأسفل للتحديث (SwipeRefreshLayout) + شاشة خطأ عربية بزر «إعادة المحاولة».
- الوضع الداكن، شريط حالة وشريط تنقل بلون `#0c0c0c`، دعم RTL، اسم عربي وأيقونة
  مشتقة من `logo.jpg`.
- حفظ حالة WebView عند دوران الشاشة (`configChanges` + `onSaveInstanceState`).
- **رفع Excel/CSV/JSON**: `onShowFileChooser` + `onActivityResult` عبر
  `ACTION_GET_CONTENT`، بدون صلاحيات تخزين.
- **تنزيل Excel/CSV/JSON/PNG**: انظر القسم التالي.

---

## كيف يعمل التنزيل؟

الموقع ينشئ الملف كـ `Blob` ثم ينشئ رابطاً مؤقتاً `blob:` وينقر عليه (`a[download]`).
بعض التنزيلات القديمة قد تستخدم `canvas.toDataURL` أي رابط `data:`، والجسر يتعامل معه.

عند `onPageFinished` يُحقن كود JS (`DownloadBridge.HOOK_JS`) يقوم بـ:

1. اعتراض `URL.createObjectURL` والاحتفاظ بمرجع الـ `Blob` (لأن الموقع يستدعي
   `revokeObjectURL` بعد 1.5 ثانية).
2. اعتراض النقر على `a[download]` في مرحلة الالتقاط (capture) قبل أن يتصرف WebView.
3. تحويل الملف إلى Base64 عبر `FileReader` ثم نداء:
   `AndroidDownload.saveBase64(filename, mime, base64)`.

> لم نستخدم `fetch(blobUrl)` لأن سياسة CSP الخاصة بالموقع لا تتضمن `blob:` في
> `connect-src`، وقد يفشل الطلب. الاحتفاظ بالـ Blob نفسه أكثر موثوقية.

الحفظ في Java:

- **Android 10+ (API 29+)**: `MediaStore.Downloads` مع
  `RELATIVE_PATH=Download` و`IS_PENDING`، بلا أي صلاحية تخزين.
- **Android 7–9 (API 24–28)**: `getExternalFilesDir(DIRECTORY_DOWNLOADS)` (مجلد
  التطبيق الخارجي، بلا صلاحية) ثم `FileProvider` + ورقة مشاركة النظام.
- Toast عربي للنجاح أو الفشل، وحد أقصى 50 ميغابايت للملف الواحد.

قيود معروفة:

- أسماء الملفات تُنظَّف من الرموز غير الصالحة، وقد يضيف MediaStore لاحقة مثل `(1)`
  عند تكرار الاسم.
- الملفات على Android 7–9 داخل مجلد التطبيق تُحذف عند إلغاء تثبيت التطبيق؛ استخدم
  «مشاركة/حفظ في Drive» إن أردت الاحتفاظ بها.
- تنزيلات ضخمة جداً (> 50MB) تُرفض عمداً. إن احتجت أكبر، ارفع الحد في
  `DownloadBridge.MAX_BYTES` أو نفّذ نقلاً مجزأً (chunked).

---

## الأمان

- لا مفاتيح ولا أسرار ولا توكنات داخل المشروع.
- `allowBackup=false` حتى لا تُنسخ بيانات WebView (بما فيها جلسة الموقع) احتياطياً.
- التنزيل مرفوض إن لم تكن الصفحة الحالية من نطاق الموقع (`isTrustedPage`).
- لا `addJavascriptInterface` إلا للجسر المحدود `AndroidDownload`، والموقع محدد
  النطاق.
- لا تعطيل لـ SSL، ولا `mixed content`، ولا `file://` access.

---

## الإصدار والتوقيع (للمرحلة القادمة)

الـ APK الحالي **debug**. للنشر:

1. أنشئ keystore وأضفه كـ GitHub Secrets:
   `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
2. أضف `signingConfigs` في `app/build.gradle` و`buildTypes.release`.
3. غيّر الـ workflow إلى `gradle assembleRelease` وارفع الناتج.
4. للنشر على Google Play يلزم:
   - `applicationId` ثابت (الحالي `com.masjedalnuman.bukhari`).
   - `versionCode` يزداد مع كل إصدار و`versionName` وصفي.
   - سياسة خصوصية (التطبيق يعرض موقعاً خارجياً ولا يجمع بيانات بنفسه).
   - أيقونة 512×512 ورسومات المتجر، وبيان Data Safety.
   - توقيع AAB (Play App Signing) بدل APK.

### إشعارات (اختياري لاحقاً)

لا توجد إشعارات حالياً. لإضافتها ستحتاج:

- صلاحية `POST_NOTIFICATIONS` (Android 13+) وطلبها وقت التشغيل.
- `NotificationChannel` وخدمة/عمل مجدول (WorkManager) إن أردت تنبيهات حضور.
- أو Web Push عبر Service Worker — لكن الموقع الحالي بلا Service Worker، وهذا
  يتطلب تعديل الموقع، وهو خارج نطاق هذا الغلاف.

### تحديث الإصدار

الإصدار الحالي **1.0.1** (`versionCode 2`). لأي إصدار جديد زد الرقمين في
`android/app/build.gradle`، مثلاً:

```gradle
versionCode 3
versionName "1.0.2"
```

ثم ارفع التغيير؛ سيبني الـ workflow نسخة جديدة.

---

## استكشاف الأخطاء

| المشكلة | الحل |
|---|---|
| شاشة «تعذّر الاتصال» | تحقّق من الإنترنت ثم اسحب للأسفل أو اضغط «إعادة المحاولة» |
| منتقي الملفات لا يفتح | ثبّت مدير ملفات (Files by Google مثلاً) |
| التنزيل لا يظهر | Android 10+: مجلد `Download`؛ Android 7–9: ورقة المشاركة تظهر بعد الحفظ |
| فشل البناء: SDK 35 غير موجود | تأكد أن خطوة `sdkmanager` نفّذت قبل البناء |
| فشل البناء: نسخة Gradle | استخدم Gradle 8.9 مع AGP 8.7.3 |

---

## تحديث الأيقونات

بعد تغيير `logo.jpg` في جذر المستودع:

```bash
python android/tools/generate_icons.py
```

يولّد مقاسات mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi (48/72/96/144/192) والأيقونة التكيفية.

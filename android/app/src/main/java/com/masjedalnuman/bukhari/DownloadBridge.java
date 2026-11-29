package com.masjedalnuman.bukhari;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/**
 * جسر التنزيل بين JavaScript والتطبيق.
 *
 * الموقع ينشئ ملفات Excel/CSV/JSON/PNG كـ Blob ثم ينقر رابطاً يحمل
 * خاصية download. حقن JS (HOOK_JS) يعترض النقر ويحوّل الـ Blob إلى
 * Base64 ثم ينادي AndroidDownload.saveBase64(...).
 *
 * سبب اعتراض URL.createObjectURL بدل fetch(blob:): سياسة CSP الخاصة
 * بالموقع لا تسمح بـ blob: في connect-src، لذا قد يفشل fetch. نحتفظ
 * بمرجع الـ Blob نفسه، وهو يبقى صالحاً حتى بعد revokeObjectURL.
 */
public final class DownloadBridge {

    private static final String TAG = "BukhariDownload";

    /** حد أمان أعلى لحجم الملف الواحد (50 ميغابايت). */
    private static final long MAX_BYTES = 50L * 1024L * 1024L;

    private static final String DEFAULT_MIME = "application/octet-stream";

    private final Context context;
    private final MainActivity activity;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    DownloadBridge(MainActivity activity) {
        this.activity = activity;
        this.context = activity.getApplicationContext();
    }

    /**
     * يُستدعى من JavaScript بعد تحويل الملف إلى Base64.
     * فك الترميز والكتابة يتمان على خيط عمل منفصل حتى لا يتعطل خيط WebView.
     */
    @JavascriptInterface
    public void saveBase64(String filename, String mime, String base64) {
        if (!activity.isTrustedPage()) {
            Log.w(TAG, "download rejected: page is not the trusted site");
            return;
        }
        if (base64 == null || base64.isEmpty()) {
            toast(R.string.download_failed);
            return;
        }

        final String safeName = sanitizeFilename(filename, mime);
        final String safeMime = sanitizeMime(mime);
        final String payload = base64;

        new Thread(() -> {
            byte[] data;
            try {
                data = Base64.decode(payload, Base64.DEFAULT);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "invalid base64 payload", e);
                toast(R.string.download_failed);
                return;
            }

            if (data.length == 0) {
                toast(R.string.download_failed);
                return;
            }
            if (data.length > MAX_BYTES) {
                toast(R.string.download_too_large);
                return;
            }

            writeFile(safeName, safeMime, data);
        }, "bukhari-download").start();
    }

    private void writeFile(String name, String mime, byte[] data) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+: مجلد التنزيلات العام عبر MediaStore، بلا صلاحيات تخزين.
                saveToMediaStore(name, mime, data);
                toastArgs(R.string.download_saved, name);
            } else {
                // Android 7–9: مجلد التطبيق الخارجي الخاص، بلا صلاحيات خطرة.
                File file = saveToAppDownloads(name, data);
                toastArgs(R.string.download_saved_share, name);
                share(file, mime);
            }
        } catch (Exception e) {
            Log.e(TAG, "failed to save download", e);
            toast(R.string.download_failed);
        }
    }

    private void saveToMediaStore(String name, String mime, byte[] data) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("MediaStore insert returned null");
        }

        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("openOutputStream returned null");
            }
            out.write(data);
            out.flush();
        } catch (IOException e) {
            try {
                resolver.delete(uri, null, null);
            } catch (Exception ignored) {
                // تجاهل فشل التنظيف.
            }
            throw e;
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, done, null, null);
    }

    private File saveToAppDownloads(String name, byte[] data) throws IOException {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) {
            dir = new File(context.getFilesDir(), "downloads");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("cannot create directory: " + dir);
        }

        File target = uniqueFile(dir, name);
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(data);
        }
        return target;
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File next = new File(dir, stem + " (" + i + ")" + extension);
            if (!next.exists()) {
                return next;
            }
        }
        return new File(dir, System.currentTimeMillis() + "-" + name);
    }

    /** فتح ورقة مشاركة النظام لملفات Android 7–9. */
    private void share(File file, String mime) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    context,
                    context.getPackageName() + ".fileprovider",
                    file);

            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(send, context.getString(R.string.share_file));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(chooser);
        } catch (Exception e) {
            // الملف محفوظ بالفعل؛ فشل المشاركة ليس فشلاً في الحفظ.
            Log.w(TAG, "could not open share sheet", e);
        }
    }

    private void toast(int resId) {
        mainHandler.post(() -> Toast.makeText(context, resId, Toast.LENGTH_LONG).show());
    }

    private void toastArgs(int resId, String arg) {
        mainHandler.post(() ->
                Toast.makeText(context, context.getString(resId, arg), Toast.LENGTH_LONG).show());
    }

    private static String sanitizeFilename(String raw, String mime) {
        String name = raw == null ? "" : raw.trim();
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }

        name = name.replaceAll("[\\p{Cntrl}]", "")
                .replaceAll("[:*?\"<>|]", "_")
                .trim();

        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            name = "bukhari-file";
        }
        if (!name.contains(".")) {
            name = name + extensionForMime(mime);
        }
        if (name.length() > 120) {
            int dot = name.lastIndexOf('.');
            String extension = (dot > 0 && name.length() - dot <= 10)
                    ? name.substring(dot)
                    : "";
            int keep = Math.min(100, name.length() - extension.length());
            name = name.substring(0, keep) + extension;
        }
        return name;
    }

    private static String sanitizeMime(String mime) {
        if (mime == null) {
            return DEFAULT_MIME;
        }
        String value = mime.trim().toLowerCase(Locale.ROOT);
        int semicolon = value.indexOf(';');
        if (semicolon >= 0) {
            value = value.substring(0, semicolon).trim();
        }
        if (value.matches("[a-z0-9.+-]+/[a-z0-9.+-]+")) {
            return value;
        }
        return DEFAULT_MIME;
    }

    private static String extensionForMime(String mime) {
        if (mime == null) {
            return "";
        }
        String value = mime.toLowerCase(Locale.ROOT);
        if (value.contains("spreadsheetml")) {
            return ".xlsx";
        }
        if (value.contains("ms-excel")) {
            return ".xls";
        }
        if (value.contains("csv")) {
            return ".csv";
        }
        if (value.contains("json")) {
            return ".json";
        }
        if (value.contains("png")) {
            return ".png";
        }
        if (value.contains("jpeg") || value.contains("jpg")) {
            return ".jpg";
        }
        if (value.contains("pdf")) {
            return ".pdf";
        }
        if (value.contains("zip")) {
            return ".zip";
        }
        if (value.startsWith("text/")) {
            return ".txt";
        }
        return "";
    }

    /**
     * كود يُحقن في صفحة الموقع بعد onPageFinished.
     *
     * - يعترض نقرات a[download] على روابط blob: و data:.
     * - يحتفظ بمراجع Blob عند إنشاء روابطها (قبل أن يعمل الموقع على
     *   revokeObjectURL).
     * - يحوّل الملف إلى Base64 ويرسله إلى AndroidDownload.saveBase64.
     */
    static final String HOOK_JS = """
            (function () {
              if (window.__bukhariDownloadHook) return;
              window.__bukhariDownloadHook = true;

              var blobs = Object.create(null);
              var order = [];
              var originalCreate = URL.createObjectURL;

              if (typeof originalCreate === 'function') {
                URL.createObjectURL = function (obj) {
                  var url = originalCreate.call(URL, obj);
                  try {
                    if (obj && typeof obj.size === 'number') {
                      blobs[url] = obj;
                      order.push(url);
                      while (order.length > 12) {
                        delete blobs[order.shift()];
                      }
                    }
                  } catch (e) {}
                  return url;
                };
              }

              function send(name, mime, base64) {
                try {
                  window.AndroidDownload.saveBase64(name || 'file', mime || '', base64);
                } catch (e) {}
              }

              function readBlob(blob, name) {
                var reader = new FileReader();
                reader.onload = function () {
                  var text = String(reader.result || '');
                  var comma = text.indexOf(',');
                  if (comma < 0) return;
                  send(name, blob.type || '', text.slice(comma + 1));
                };
                reader.readAsDataURL(blob);
              }

              function handle(anchor) {
                var href = anchor.getAttribute('href') || '';
                var name = anchor.getAttribute('download') || 'file';

                if (/^data:/i.test(href)) {
                  var comma = href.indexOf(',');
                  if (comma < 0) return false;
                  var meta = href.slice(5, comma);
                  var payload = href.slice(comma + 1);
                  var mime = meta.split(';')[0] || '';
                  if (!/;base64/i.test(meta)) {
                    try {
                      payload = btoa(unescape(encodeURIComponent(decodeURIComponent(payload))));
                    } catch (e) {
                      return false;
                    }
                  }
                  send(name, mime, payload);
                  return true;
                }

                if (!/^blob:/i.test(href)) return false;
                var blob = blobs[href];
                if (!blob) return false;
                readBlob(blob, name);
                delete blobs[href];
                return true;
              }

              document.addEventListener('click', function (event) {
                var target = event.target;
                var anchor = target && target.closest
                  ? target.closest('a[download]')
                  : null;
                if (!anchor) return;
                if (!handle(anchor)) return;
                event.preventDefault();
                event.stopPropagation();
              }, true);

              var originalClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function () {
                if (this.hasAttribute && this.hasAttribute('download') && handle(this)) {
                  return;
                }
                return originalClick.apply(this, arguments);
              };
            })();
            """;
}

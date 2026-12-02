package com.mycute81.planner;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * 나의 플래너 — 앱 안에 번들된 index.html을 WebView로 띄웁니다.
 * localStorage(자동 저장·동기화 설정)를 쓰기 위해 DomStorage를 켜고,
 * Google Apps Script 동기화(fetch)를 위해 파일 페이지의 외부 요청을 허용합니다.
 *
 * 알림: 웹 화면의 알림이 실제 안드로이드 상단 알림창에도 뜨도록
 * `AndroidPlanner.notify(title, body)` 자바스크립트 인터페이스를 등록합니다.
 * (API 33+ POST_NOTIFICATIONS 런타임 권한 요청 · API 26+ NotificationChannel 생성)
 *
 * 백업: 웹 화면의 '백업 저장'은 브라우저 내려받기가 동작하지 않아서
 * `AndroidPlanner.saveBackup(filename, content)` 로 공용 Download 폴더에
 * 실제 JSON 파일을 씁니다. 결과는 {"ok":true,"path":"..."} JSON 문자열로 돌려줍니다.
 * (API 29+ MediaStore.Downloads · 그 아래는 WRITE_EXTERNAL_STORAGE 권한)
 *
 * 사진: 식단 화면의 `<input type="file" accept="image/*">`가 WebView에서 동작하려면
 * WebChromeClient.onShowFileChooser 구현이 꼭 필요합니다. 카메라(capture) 요청이면
 * ACTION_IMAGE_CAPTURE를, 아니면 갤러리(ACTION_GET_CONTENT)를 열어 고른 사진의
 * content:// URI를 onActivityResult에서 웹 화면에 돌려줍니다.
 */
public class MainActivity extends Activity {

    private static final String CHANNEL_ID = "planner_reminders";
    private static final String CHANNEL_NAME = "플래너 알림";
    private static final int REQ_POST_NOTIFICATIONS = 1001;
    private static final int REQ_FILE_CHOOSER = 1002;
    private static final int REQ_WRITE_STORAGE = 1003;
    private static final int NOTI_ID = 4201;

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private Uri cameraOutputUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        createNotificationChannel();
        askNotificationPermission();

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setSupportZoom(false);

        webView.addJavascriptInterface(new PlannerBridge(), "AndroidPlanner");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new PlannerChromeClient());
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    /* ---------------- 알림 채널 · 권한 ---------------- */

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("할 일 알림 시간과 동기화 결과를 알려 줍니다.");
            channel.enableVibration(true);
            nm.createNotificationChannel(channel);
        } catch (Exception e) {
            /* 채널을 못 만들어도 앱 화면은 그대로 쓸 수 있다 */
        }
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQ_POST_NOTIFICATIONS);
            }
        } catch (Exception e) {
            /* 권한 요청 실패 시 앱 안 배너로만 알린다 */
        }
    }

    private boolean canNotify() {
        if (Build.VERSION.SDK_INT < 33) return true;
        try {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    /* ---------------- 상단 알림 표시 ---------------- */

    private void postNotification(String title, String body) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            String safeTitle = (title == null || title.length() == 0) ? "나의 플래너" : title;
            String safeBody = (body == null) ? "" : body;

            Intent intent = new Intent(this, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = PendingIntent.getActivity(this, 0, intent, flags);

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                builder = new Notification.Builder(this, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(this);
                builder.setPriority(Notification.PRIORITY_HIGH);
            }
            builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(safeTitle)
                    .setContentText(safeBody)
                    .setStyle(new Notification.BigTextStyle().bigText(safeBody))
                    .setAutoCancel(true)
                    .setContentIntent(pending);

            nm.notify(NOTI_ID, builder.build());
        } catch (Exception e) {
            /* 알림 권한이 없거나 알림이 막혀 있으면 조용히 넘어간다 (앱 안 배너는 그대로 뜬다) */
        }
    }

    /** 웹 화면(index.html)에서 window.AndroidPlanner.notify(...) 로 부르는 다리 */
    public class PlannerBridge {
        @JavascriptInterface
        public void notify(String title, String body) {
            postNotification(title, body);
        }

        @JavascriptInterface
        public boolean canNotify() {
            return canNotify();
        }

        @JavascriptInterface
        public String platform() {
            return "android";
        }

        /** 웹 화면의 '백업 저장' — 공용 Download 폴더에 JSON 파일을 실제로 쓴다 */
        @JavascriptInterface
        public String saveBackup(String filename, String content) {
            String name = safeFileName(filename);
            String shown = "다운로드 폴더 › MyPlanner › " + name;
            try {
                String text = (content == null) ? "{}" : content;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    values.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS + "/MyPlanner");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return backupResult(false, null, "저장 위치를 만들지 못했어요");
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out == null) return backupResult(false, null, "파일을 열지 못했어요");
                    try {
                        out.write(text.getBytes("UTF-8"));
                        out.flush();
                    } finally {
                        try { out.close(); } catch (Exception e) { /* 이미 닫힘 */ }
                    }
                    return backupResult(true, shown, null);
                }

                if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                            REQ_WRITE_STORAGE);
                    return backupResult(false, null, "저장 권한을 허용한 뒤 다시 눌러 주세요");
                }
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "MyPlanner");
                if (!dir.exists() && !dir.mkdirs()) {
                    return backupResult(false, null, "저장 폴더를 만들지 못했어요");
                }
                FileOutputStream fos = new FileOutputStream(new File(dir, name));
                try {
                    fos.write(text.getBytes("UTF-8"));
                    fos.flush();
                } finally {
                    try { fos.close(); } catch (Exception e) { /* 이미 닫힘 */ }
                }
                return backupResult(true, shown, null);
            } catch (Exception e) {
                String msg = e.getMessage();
                return backupResult(false, null, (msg == null) ? e.toString() : msg);
            }
        }

        private String safeFileName(String filename) {
            String name = (filename == null) ? "" : filename.trim();
            int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            if (slash >= 0) name = name.substring(slash + 1);
            name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (name.length() == 0) name = "planner_backup.json";
            if (!name.toLowerCase().endsWith(".json")) name = name + ".json";
            return name;
        }

        private String backupResult(boolean ok, String path, String error) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\"ok\":").append(ok ? "true" : "false");
            if (path != null) sb.append(",\"path\":\"").append(jsonEscape(path)).append('"');
            if (error != null) sb.append(",\"error\":\"").append(jsonEscape(error)).append('"');
            sb.append('}');
            return sb.toString();
        }

        private String jsonEscape(String s) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '\\': sb.append("\\\\"); break;
                    case '"': sb.append("\\\""); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                        else sb.append(c);
                }
            }
            return sb.toString();
        }
    }

    /* ---------------- 사진 선택 (갤러리 · 카메라) ---------------- */

    /** 웹 화면의 <input type="file"> 이 부르는 자리 — 갤러리/카메라를 열고 결과를 돌려준다 */
    private class PlannerChromeClient extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (filePathCallback != null) {
                try { filePathCallback.onReceiveValue(null); } catch (Exception e) { /* 이전 요청 정리 */ }
            }
            filePathCallback = callback;
            cameraOutputUri = null;

            boolean capture = false;
            try { capture = (params != null && params.isCaptureEnabled()); } catch (Exception e) { capture = false; }

            if (capture) {
                Intent camera = buildCameraIntent();
                if (camera != null) {
                    try {
                        startActivityForResult(camera, REQ_FILE_CHOOSER);
                        return true;
                    } catch (ActivityNotFoundException e) {
                        cameraOutputUri = null;
                    } catch (Exception e) {
                        cameraOutputUri = null;
                    }
                }
            }

            Intent content = new Intent(Intent.ACTION_GET_CONTENT);
            content.addCategory(Intent.CATEGORY_OPENABLE);
            content.setType("image/*");
            /* 여러 장을 한 번에 고를 수 있는 요청이면 갤러리에서 다중 선택을 열어 준다
               (고른 사진들은 onActivityResult의 getClipData로 모두 돌려준다) */
            boolean multiple = false;
            try {
                multiple = (params != null
                        && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
            } catch (Exception e) {
                multiple = false;
            }
            if (multiple) content.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(Intent.createChooser(content, "음식 사진"), REQ_FILE_CHOOSER);
            } catch (ActivityNotFoundException e) {
                filePathCallback = null;
                if (callback != null) callback.onReceiveValue(null);
                return false;
            } catch (Exception e) {
                filePathCallback = null;
                if (callback != null) callback.onReceiveValue(null);
                return false;
            }
            return true;
        }
    }

    /** 카메라 앱으로 사진을 찍어 cache/capture 폴더에 저장하도록 인텐트를 만든다 */
    private Intent buildCameraIntent() {
        try {
            File dir = new File(getCacheDir(), "capture");
            if (!dir.exists()) dir.mkdirs();
            File shot = new File(dir, "meal_" + System.currentTimeMillis() + ".jpg");
            Uri out = PlannerFileProvider.uriFor(shot);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, out);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (intent.resolveActivity(getPackageManager()) == null) return null;
            cameraOutputUri = out;
            return intent;
        } catch (Exception e) {
            return null;
        }
    }

    /** 카메라/갤러리에서 고른 사진을 웹 화면에 돌려준다 */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_FILE_CHOOSER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        ValueCallback<Uri[]> callback = filePathCallback;
        filePathCallback = null;
        if (callback == null) return;

        Uri[] result = null;
        if (resultCode == Activity.RESULT_OK) {
            try {
                if (data != null && data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    result = new Uri[count];
                    for (int i = 0; i < count; i++) {
                        result[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data != null && data.getData() != null) {
                    result = new Uri[]{ data.getData() };
                } else if (cameraOutputUri != null) {
                    result = new Uri[]{ cameraOutputUri };
                }
            } catch (Exception e) {
                result = (cameraOutputUri != null) ? new Uri[]{ cameraOutputUri } : null;
            }
        }
        cameraOutputUri = null;
        try { callback.onReceiveValue(result); } catch (Exception e) { /* 웹 화면이 이미 닫힌 경우 */ }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}

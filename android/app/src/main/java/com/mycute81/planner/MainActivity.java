package com.mycute81.planner;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * 나의 플래너 — 앱 안에 번들된 index.html을 WebView로 띄웁니다.
 * localStorage(자동 저장·동기화 설정)를 쓰기 위해 DomStorage를 켜고,
 * Google Apps Script 동기화(fetch)를 위해 파일 페이지의 외부 요청을 허용합니다.
 *
 * 알림: 웹 화면의 알림이 실제 안드로이드 상단 알림창에도 뜨도록
 * `AndroidPlanner.notify(title, body)` 자바스크립트 인터페이스를 등록합니다.
 * (API 33+ POST_NOTIFICATIONS 런타임 권한 요청 · API 26+ NotificationChannel 생성)
 */
public class MainActivity extends Activity {

    private static final String CHANNEL_ID = "planner_reminders";
    private static final String CHANNEL_NAME = "플래너 알림";
    private static final int REQ_POST_NOTIFICATIONS = 1001;
    private static final int NOTI_ID = 4201;

    private WebView webView;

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

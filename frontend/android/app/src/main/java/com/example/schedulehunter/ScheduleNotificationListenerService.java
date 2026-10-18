package com.example.schedulehunter;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Set;

public class ScheduleNotificationListenerService extends NotificationListenerService {
    private static final String TAG = "ScheduleNotification";

    static void requestReconnect(Context context) {
        if (context == null || !NotificationCaptureStore.isEnabled(context)) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            requestRebind(new ComponentName(context, ScheduleNotificationListenerService.class));
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to request notification-listener rebind", error);
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Log.i(TAG, "Notification listener connected");

        // Some Android vendors keep the permission enabled while silently dropping the
        // listener process. Replaying only fresh active notifications after reconnection
        // prevents messages posted during that gap from being lost. The capture store's
        // signature window still protects against duplicate delivery.
        try {
            StatusBarNotification[] activeNotifications = getActiveNotifications();
            if (activeNotifications == null) return;
            for (StatusBarNotification notification : activeNotifications) {
                onNotificationPosted(notification);
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to replay active notifications after reconnect", error);
        }
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        Log.w(TAG, "Notification listener disconnected; requesting rebind");
        requestReconnect(getApplicationContext());
    }

    @Override
    public void onNotificationPosted(StatusBarNotification statusBarNotification) {
        if (statusBarNotification == null || !NotificationCaptureStore.isEnabled(this)) return;
        if (getPackageName().equals(statusBarNotification.getPackageName())) return;

        String packageName = statusBarNotification.getPackageName();
        long capturedAt = System.currentTimeMillis();
        if (!NotificationCaptureStore.isSupportedSource(packageName)
            || !NotificationCaptureStore.isFreshNotification(statusBarNotification.getPostTime(), capturedAt)) return;

        String appName = resolveAppName(packageName);
        NotificationCaptureStore.recordSource(this, packageName, appName);
        if (!NotificationCaptureStore.isSourceAllowed(this, packageName)) return;

        Notification notification = statusBarNotification.getNotification();
        if (notification == null || shouldIgnore(notification)) return;

        Bundle extras = notification.extras;
        String title = readText(extras, Notification.EXTRA_TITLE);
        String text = readText(extras, Notification.EXTRA_TEXT);
        String bigText = readText(extras, Notification.EXTRA_BIG_TEXT);
        // EXTRA_SUB_TEXT frequently contains the chat app's display timestamp. Passing it to
        // the parser makes every ordinary message look like a schedule, so only message text
        // fields are included here.
        String sourceText = joinUnique(title, text, bigText);
        if (sourceText.isEmpty()
            || NotificationCaptureStore.containsSensitiveContent(sourceText)
            || !NotificationCaptureStore.containsScheduleHint(sourceText)) return;

        String signature = NotificationCaptureStore.sha256(
            packageName + "|" + statusBarNotification.getKey() + "|"
                + statusBarNotification.getPostTime() + "|" + sourceText
        );
        if (!NotificationCaptureStore.shouldCapture(this, signature, capturedAt)) return;

        JSONObject event = new JSONObject();
        try {
            event.put("event_id", NotificationCaptureStore.sha256(signature + "|" + capturedAt));
            event.put("notification_key", statusBarNotification.getKey());
            event.put("package_name", packageName);
            event.put("app_name", appName);
            event.put("input_type", "notification");
            event.put("posted_at", statusBarNotification.getPostTime());
            event.put("captured_at", capturedAt);
            event.put("title", title);
            event.put("text", text);
            event.put("source_text", sourceText);
        } catch (Exception ignored) {
            return;
        }

        NotificationCaptureStore.enqueue(this, event);
        if (SystemNotificationPlugin.isAppForeground()) {
            SystemNotificationPlugin.dispatchCaptured(event);
        } else {
            BackgroundCandidateProcessor.process(getApplicationContext(), event);
        }
    }

    private boolean shouldIgnore(Notification notification) {
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return true;
        if ((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0) return true;
        if (notification.category == null) return false;
        return Notification.CATEGORY_SERVICE.equals(notification.category)
            || Notification.CATEGORY_PROGRESS.equals(notification.category)
            || Notification.CATEGORY_SYSTEM.equals(notification.category);
    }

    private String resolveAppName(String packageName) {
        PackageManager manager = getPackageManager();
        try {
            ApplicationInfo info = manager.getApplicationInfo(packageName, 0);
            return manager.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException error) {
            return packageName;
        }
    }

    private String readText(Bundle extras, String key) {
        if (extras == null) return "";
        CharSequence value = extras.getCharSequence(key);
        return value == null ? "" : value.toString().trim();
    }

    private String joinUnique(String... values) {
        Set<String> unique = new LinkedHashSet<>();
        for (String value : values) {
            if (!TextUtils.isEmpty(value)) unique.add(value.trim());
        }
        return TextUtils.join("\n", unique);
    }
}

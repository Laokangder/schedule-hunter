package com.example.schedulehunter;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import androidx.core.app.NotificationManagerCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

@CapacitorPlugin(name = "SystemNotificationListener")
public class SystemNotificationPlugin extends Plugin {
    private static final int MAX_SHARED_TEXT_LENGTH = 100_000;
    private static volatile SystemNotificationPlugin activeInstance;
    private static volatile boolean appForeground;

    @Override
    public void load() {
        activeInstance = this;
    }

    @Override
    protected void handleOnDestroy() {
        if (activeInstance == this) activeInstance = null;
    }

    @PluginMethod
    public void checkPermission(PluginCall call) {
        boolean granted = NotificationManagerCompat.getEnabledListenerPackages(getContext()).contains(getContext().getPackageName());
        JSObject result = new JSObject();
        result.put("supported", true);
        result.put("granted", granted);
        result.put("enabled", NotificationCaptureStore.isEnabled(getContext()));
        call.resolve(result);
    }

    @PluginMethod
    public void openPermissionSettings(PluginCall call) {
        try {
            Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            getActivity().startActivity(intent);
            call.resolve();
        } catch (Exception error) {
            call.reject("无法打开系统通知使用权设置", error);
        }
    }

    @PluginMethod
    public void setEnabled(PluginCall call) {
        Boolean enabled = call.getBoolean("enabled", true);
        NotificationCaptureStore.setEnabled(getContext(), Boolean.TRUE.equals(enabled));
        JSObject result = new JSObject();
        result.put("enabled", Boolean.TRUE.equals(enabled));
        call.resolve(result);
    }

    @PluginMethod
    public void setBackendUrl(PluginCall call) {
        String backendUrl = call.getString("backendUrl", "");
        if (!backendUrl.isEmpty() && !backendUrl.startsWith("http://") && !backendUrl.startsWith("https://")) {
            call.reject("后端地址必须以 http:// 或 https:// 开头");
            return;
        }
        while (backendUrl.endsWith("/")) backendUrl = backendUrl.substring(0, backendUrl.length() - 1);
        NotificationCaptureStore.setBackendUrl(getContext(), backendUrl);
        JSObject result = new JSObject();
        result.put("configured", !backendUrl.isEmpty());
        call.resolve(result);
    }

    @PluginMethod
    public void getPending(PluginCall call) {
        JSONArray pending = NotificationCaptureStore.getPending(getContext());
        JSObject result = new JSObject();
        try {
            result.put("notifications", new JSArray(pending.toString()));
            call.resolve(result);
        } catch (JSONException error) {
            call.reject("读取待处理通知失败", error);
        }
    }

    @PluginMethod
    public void acknowledge(PluginCall call) {
        JSArray eventIds = call.getArray("eventIds", new JSArray());
        int removed = NotificationCaptureStore.acknowledge(getContext(), eventIds);
        JSObject result = new JSObject();
        result.put("removed", removed);
        call.resolve(result);
    }

    @PluginMethod
    public void getSources(PluginCall call) {
        JSObject result = new JSObject();
        try {
            result.put("sources", new JSArray(NotificationCaptureStore.getSources(getContext()).toString()));
            call.resolve(result);
        } catch (JSONException error) {
            call.reject("读取通知来源失败", error);
        }
    }

    @PluginMethod
    public void setSourceEnabled(PluginCall call) {
        String packageName = call.getString("packageName", "");
        if (packageName.isEmpty()) {
            call.reject("缺少应用包名");
            return;
        }
        Boolean enabled = call.getBoolean("enabled", true);
        NotificationCaptureStore.setSourceAllowed(getContext(), packageName, Boolean.TRUE.equals(enabled));
        JSObject result = new JSObject();
        result.put("package_name", packageName);
        result.put("enabled", Boolean.TRUE.equals(enabled));
        call.resolve(result);
    }

    static void dispatchCaptured(JSONObject event) {
        SystemNotificationPlugin instance = activeInstance;
        if (instance == null || instance.getActivity() == null) return;
        instance.getActivity().runOnUiThread(() -> {
            try {
                instance.notifyListeners("notificationCaptured", JSObject.fromJSONObject(event), true);
            } catch (JSONException ignored) {}
        });
    }

    static boolean isAppForeground() {
        return appForeground;
    }

    static void setAppForeground(boolean foreground) {
        appForeground = foreground;
    }

    static void handleShareIntent(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;

        String sourceText = readSharedText(context, intent);
        if (sourceText.isEmpty() || NotificationCaptureStore.containsSensitiveContent(sourceText)) return;

        long capturedAt = System.currentTimeMillis();
        JSONObject event = new JSONObject();
        try {
            String signature = NotificationCaptureStore.sha256("intent|" + sourceText);
            event.put("event_id", NotificationCaptureStore.sha256(signature + "|" + capturedAt));
            event.put("package_name", NotificationCaptureStore.SHARE_SOURCE_PACKAGE);
            event.put("app_name", "备忘录分享");
            event.put("input_type", "intent");
            event.put("posted_at", capturedAt);
            event.put("captured_at", capturedAt);
            event.put("title", "分享给日程猎人");
            event.put("text", sourceText);
            event.put("source_text", sourceText);
        } catch (JSONException ignored) {
            return;
        }

        NotificationCaptureStore.enqueue(context, event);
        dispatchCaptured(event);
        intent.removeExtra(Intent.EXTRA_TEXT);
        intent.removeExtra(Intent.EXTRA_STREAM);
        intent.setAction(null);
    }

    private static String readSharedText(Context context, Intent intent) {
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared != null && !shared.toString().trim().isEmpty()) {
            return limitSharedText(shared.toString());
        }

        Uri streamUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (streamUri == null || context == null) return "";

        StringBuilder result = new StringBuilder();
        try (InputStream stream = context.getContentResolver().openInputStream(streamUri);
             BufferedReader reader = stream == null ? null : new BufferedReader(
                 new InputStreamReader(stream, StandardCharsets.UTF_8)
             )) {
            if (reader == null) return "";
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) >= 0 && result.length() < MAX_SHARED_TEXT_LENGTH) {
                int remaining = MAX_SHARED_TEXT_LENGTH - result.length();
                result.append(buffer, 0, Math.min(count, remaining));
            }
        } catch (IOException | SecurityException ignored) {
            return "";
        }
        return limitSharedText(result.toString());
    }

    private static String limitSharedText(String value) {
        String normalized = value == null ? "" : value.replace("\uFEFF", "").trim();
        return normalized.length() <= MAX_SHARED_TEXT_LENGTH
            ? normalized
            : normalized.substring(0, MAX_SHARED_TEXT_LENGTH).trim();
    }

}

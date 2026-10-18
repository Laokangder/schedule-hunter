package com.example.schedulehunter;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class NotificationCaptureStore {
    private static final String PREFS_NAME = "system_notification_capture";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_QUEUE = "pending_notifications";
    private static final String KEY_DEDUPE = "notification_dedupe";
    private static final String KEY_BACKEND_URL = "backend_url";
    private static final String KEY_SOURCE_RULES = "source_rules";
    private static final String KEY_OBSERVED_SOURCES = "observed_sources";
    static final String SHARE_SOURCE_PACKAGE = "android.intent.action.SEND";
    private static final int MAX_QUEUE_SIZE = 100;
    private static final long MAX_PENDING_AGE_MS = 2 * 60 * 1000L;
    private static final long MAX_PARSED_CANDIDATE_AGE_MS = 24 * 60 * 60 * 1000L;
    private static final long DEDUPE_WINDOW_MS = 2 * 60 * 1000L;
    private static final long DEDUPE_RETENTION_MS = 10 * 60 * 1000L;

    private static final Set<String> SUPPORTED_SOURCE_PACKAGES = new HashSet<>(Arrays.asList(
        "com.tencent.mobileqq",
        "com.tencent.mm",
        "com.android.mms",
        "com.android.messaging",
        "com.google.android.apps.messaging",
        "com.vivo.mms"
    ));

    private static final Pattern SENSITIVE_PATTERN = Pattern.compile(
        "(验证码|校验码|动态码|一次性密码|otp|one[- ]?time password|password|passcode|支付密码|银行卡|银行余额|账户余额|付款码|收款码)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TIME_HINT_PATTERN = Pattern.compile(
        "(今天|明天|后天|今晚|上午|下午|中午|晚上|凌晨|周[一二三四五六日天]|星期[一二三四五六日天]|礼拜[一二三四五六日天]|"
            + "\\d{1,2}\u6708\\d{1,2}\u65e5|(?<!\\d)(?:[01]?\\d|2[0-3])[点时](?:[0-5]?\\d分?)?(?!\\d)|"
            + "(?:零|〇|一|二|两|三|四|五|六|七|八|九|十|十一|十二|十三|十四|十五|十六|十七|十八|十九|二十|二十一|二十二|二十三)[点时](?:半|[零〇一二两三四五六七八九十]{1,3}分?)?|"
            + "(?<!\\d)(?:[01]?\\d|2[0-3])[:：][0-5]\\d(?!\\d)|\\d+\\s*(分钟|小时|天)后|"
            + "today|tomorrow|tonight|monday|tuesday|wednesday|thursday|friday|saturday|sunday)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SCHEDULE_ACTION_PATTERN = Pattern.compile(
        "(开会|会议|团会|班会|例会|座谈会|研讨会|讲座|答辩|汇报|活动|上课|有课|课程|考试|面试|吃饭|聚餐|约饭|见面|集合|出发|到达|看电影|跑步|运动|学习|复习|"
            + "工作|加班|买东西|取快递|打电话|提醒|预约|截止|提交|签到|值班|睡觉|起床|出差|旅行)",
        Pattern.CASE_INSENSITIVE
    );

    private NotificationCaptureStore() {}

    static synchronized boolean isEnabled(Context context) {
        return preferences(context).getBoolean(KEY_ENABLED, true);
    }

    static synchronized void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    static synchronized void setBackendUrl(Context context, String backendUrl) {
        preferences(context).edit().putString(KEY_BACKEND_URL, backendUrl == null ? "" : backendUrl.trim()).apply();
    }

    static synchronized String getBackendUrl(Context context) {
        return preferences(context).getString(KEY_BACKEND_URL, "");
    }

    static synchronized boolean isSourceAllowed(Context context, String packageName) {
        if (!isSupportedSource(packageName)) return false;
        JSONObject rules = readObject(preferences(context).getString(KEY_SOURCE_RULES, "{}"));
        return !rules.has(packageName) || rules.optBoolean(packageName, true);
    }

    static synchronized void setSourceAllowed(Context context, String packageName, boolean allowed) {
        if (!isSupportedSource(packageName)) return;
        SharedPreferences prefs = preferences(context);
        JSONObject rules = readObject(prefs.getString(KEY_SOURCE_RULES, "{}"));
        try { rules.put(packageName, allowed); } catch (JSONException ignored) {}
        prefs.edit().putString(KEY_SOURCE_RULES, rules.toString()).apply();
    }

    static synchronized void recordSource(Context context, String packageName, String appName) {
        if (!isSupportedSource(packageName)) return;
        SharedPreferences prefs = preferences(context);
        JSONObject sources = readObject(prefs.getString(KEY_OBSERVED_SOURCES, "{}"));
        try { sources.put(packageName, appName == null || appName.isEmpty() ? packageName : appName); } catch (JSONException ignored) {}
        prefs.edit().putString(KEY_OBSERVED_SOURCES, sources.toString()).apply();
    }

    static synchronized JSONArray getSources(Context context) {
        SharedPreferences prefs = preferences(context);
        JSONObject sources = readObject(prefs.getString(KEY_OBSERVED_SOURCES, "{}"));
        JSONObject rules = readObject(prefs.getString(KEY_SOURCE_RULES, "{}"));
        JSONArray result = new JSONArray();
        Iterator<String> keys = sources.keys();
        while (keys.hasNext()) {
            String packageName = keys.next();
            if (!isSupportedSource(packageName)) continue;
            JSONObject item = new JSONObject();
            try {
                item.put("package_name", packageName);
                item.put("app_name", sources.optString(packageName, packageName));
                item.put("enabled", !rules.has(packageName) || rules.optBoolean(packageName, true));
                result.put(item);
            } catch (JSONException ignored) {}
        }
        return result;
    }

    static boolean containsSensitiveContent(String text) {
        return text != null && SENSITIVE_PATTERN.matcher(text).find();
    }

    static boolean containsScheduleHint(String text) {
        return text != null
            && TIME_HINT_PATTERN.matcher(text).find()
            && SCHEDULE_ACTION_PATTERN.matcher(text).find();
    }

    static boolean isSupportedSource(String packageName) {
        return packageName != null && SUPPORTED_SOURCE_PACKAGES.contains(packageName);
    }

    static boolean isAcceptedEventSource(String packageName, String inputType) {
        return isSupportedSource(packageName)
            || (SHARE_SOURCE_PACKAGE.equals(packageName) && "intent".equals(inputType));
    }

    static boolean isFreshNotification(long postedAt, long now) {
        return postedAt > 0 && Math.abs(now - postedAt) <= MAX_PENDING_AGE_MS;
    }

    static synchronized boolean shouldCapture(Context context, String signature, long now) {
        SharedPreferences prefs = preferences(context);
        Map<String, Long> entries = readDedupeEntries(prefs.getString(KEY_DEDUPE, "{}"));
        entries.entrySet().removeIf(entry -> now - entry.getValue() > DEDUPE_RETENTION_MS);

        Long previous = entries.get(signature);
        if (previous != null && now - previous < DEDUPE_WINDOW_MS) {
            writeDedupeEntries(prefs, entries);
            return false;
        }

        entries.put(signature, now);
        writeDedupeEntries(prefs, entries);
        return true;
    }

    static synchronized void enqueue(Context context, JSONObject event) {
        if (event == null || !isAcceptedEventSource(
            event.optString("package_name", ""),
            event.optString("input_type", "")
        )) return;
        SharedPreferences prefs = preferences(context);
        JSONArray current = readArray(prefs.getString(KEY_QUEUE, "[]"));
        JSONArray next = new JSONArray();
        int start = Math.max(0, current.length() - (MAX_QUEUE_SIZE - 1));
        long now = System.currentTimeMillis();
        for (int index = start; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (isPendingEventFresh(item, now)) next.put(item);
        }
        next.put(event);
        prefs.edit().putString(KEY_QUEUE, next.toString()).apply();
    }

    static synchronized JSONArray getPending(Context context) {
        SharedPreferences prefs = preferences(context);
        JSONArray current = readArray(prefs.getString(KEY_QUEUE, "[]"));
        JSONArray fresh = new JSONArray();
        long now = System.currentTimeMillis();
        for (int index = 0; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (isPendingEventFresh(item, now)) fresh.put(item);
        }
        prefs.edit().putString(KEY_QUEUE, fresh.toString()).apply();
        return fresh;
    }

    static synchronized JSONObject getEvent(Context context, String eventId) {
        JSONArray current = getPending(context);
        for (int index = 0; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (item != null && eventId.equals(item.optString("event_id"))) return item;
        }
        return null;
    }

    static synchronized void markSnoozed(Context context, String eventId, long snoozedUntil) {
        SharedPreferences prefs = preferences(context);
        JSONArray current = readArray(prefs.getString(KEY_QUEUE, "[]"));
        for (int index = 0; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (item == null || !eventId.equals(item.optString("event_id"))) continue;
            try { item.put("snoozed_until", snoozedUntil); } catch (JSONException ignored) {}
        }
        prefs.edit().putString(KEY_QUEUE, current.toString()).apply();
    }

    static synchronized JSONObject attachParsedResponse(Context context, String eventId, JSONObject response) {
        SharedPreferences prefs = preferences(context);
        JSONArray current = readArray(prefs.getString(KEY_QUEUE, "[]"));
        JSONArray next = new JSONArray();
        JSONObject updated = null;
        for (int index = 0; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (item == null) continue;
            if (eventId.equals(item.optString("event_id"))) {
                try {
                    item.put("parsed_response", response);
                    item.put("parsed_at", System.currentTimeMillis());
                    updated = item;
                } catch (JSONException ignored) {}
            }
            next.put(item);
        }
        prefs.edit().putString(KEY_QUEUE, next.toString()).commit();
        return updated;
    }

    static synchronized int acknowledge(Context context, JSONArray eventIds) {
        Set<String> ids = new HashSet<>();
        if (eventIds != null) {
            for (int index = 0; index < eventIds.length(); index++) {
                String id = eventIds.optString(index, "");
                if (!id.isEmpty()) ids.add(id);
            }
        }

        SharedPreferences prefs = preferences(context);
        JSONArray current = readArray(prefs.getString(KEY_QUEUE, "[]"));
        JSONArray next = new JSONArray();
        int removed = 0;
        for (int index = 0; index < current.length(); index++) {
            JSONObject item = current.optJSONObject(index);
            if (item == null) continue;
            if (ids.contains(item.optString("event_id"))) {
                removed++;
            } else {
                next.put(item);
            }
        }
        prefs.edit().putString(KEY_QUEUE, next.toString()).apply();
        return removed;
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte item : bytes) result.append(String.format(Locale.US, "%02x", item));
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static JSONArray readArray(String raw) {
        try {
            return new JSONArray(raw == null ? "[]" : raw);
        } catch (JSONException error) {
            return new JSONArray();
        }
    }

    private static JSONObject readObject(String raw) {
        try {
            return new JSONObject(raw == null ? "{}" : raw);
        } catch (JSONException error) {
            return new JSONObject();
        }
    }

    private static boolean isPendingEventFresh(JSONObject event, long now) {
        if (event == null || !isAcceptedEventSource(
            event.optString("package_name", ""),
            event.optString("input_type", "")
        )) return false;
        long snoozedUntil = event.optLong("snoozed_until", 0L);
        if (snoozedUntil > now) return true;

        if (event.has("parsed_response")) {
            long parsedAt = event.optLong("parsed_at", event.optLong("captured_at", 0L));
            return parsedAt > 0 && now - parsedAt <= MAX_PARSED_CANDIDATE_AGE_MS;
        }

        long capturedAt = event.optLong("captured_at", 0L);
        return isFreshNotification(capturedAt, now);
    }

    private static Map<String, Long> readDedupeEntries(String raw) {
        Map<String, Long> result = new HashMap<>();
        try {
            JSONObject object = new JSONObject(raw == null ? "{}" : raw);
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                result.put(key, object.optLong(key, 0L));
            }
        } catch (JSONException ignored) {}
        return result;
    }

    private static void writeDedupeEntries(SharedPreferences prefs, Map<String, Long> entries) {
        JSONObject object = new JSONObject();
        for (Map.Entry<String, Long> entry : entries.entrySet()) {
            try {
                object.put(entry.getKey(), entry.getValue());
            } catch (JSONException ignored) {}
        }
        prefs.edit().putString(KEY_DEDUPE, object.toString()).apply();
    }
}

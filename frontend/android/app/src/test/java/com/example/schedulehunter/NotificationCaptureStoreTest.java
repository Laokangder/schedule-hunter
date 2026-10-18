package com.example.schedulehunter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationCaptureStoreTest {
    @Test
    public void onlySupportedChatAndSmsPackagesAreAccepted() {
        assertTrue(NotificationCaptureStore.isSupportedSource("com.tencent.mobileqq"));
        assertTrue(NotificationCaptureStore.isSupportedSource("com.tencent.mm"));
        assertTrue(NotificationCaptureStore.isSupportedSource("com.android.mms"));
        assertFalse(NotificationCaptureStore.isSupportedSource("com.vivo.weather"));
        assertFalse(NotificationCaptureStore.isSupportedSource("com.android.notes"));
        assertTrue(NotificationCaptureStore.isAcceptedEventSource("android.intent.action.SEND", "intent"));
        assertFalse(NotificationCaptureStore.isAcceptedEventSource("com.android.notes", "notification"));
    }

    @Test
    public void scheduleHintRequiresValidTimeAndAction() {
        assertTrue(NotificationCaptureStore.containsScheduleHint("明天晚上九点吃饭"));
        assertTrue(NotificationCaptureStore.containsScheduleHint("10分钟后去睡觉"));
        assertTrue(NotificationCaptureStore.containsScheduleHint("九点在教室召开团会"));

        assertFalse(NotificationCaptureStore.containsScheduleHint(
            "计算方法 2026 秋李老师\n刘思邑 2025303430: 2"
        ));
        assertFalse(NotificationCaptureStore.containsScheduleHint("19:07 收到一条普通消息"));
        assertFalse(NotificationCaptureStore.containsScheduleHint("今晚天气晴朗"));
    }

    @Test
    public void onlyRecentlyPostedNotificationsAreFresh() {
        long now = 1_000_000L;
        assertTrue(NotificationCaptureStore.isFreshNotification(now - 1_000L, now));
        assertFalse(NotificationCaptureStore.isFreshNotification(now - 120_001L, now));
    }
}

package com.heonotilbeonji.admin;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.media.AudioAttributes;
import android.provider.Settings;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {25, 28, 35})
public class PickupAlertsTest {
    @Test public void backgroundNotificationHasChimeVibrationAndInboxTarget() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(context.getResources().openRawResource(R.raw.pickup_chime).available() > 1000);
        assertTrue(PickupAlerts.notifyRequest(context, false));
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        Notification notification = shadowOf(manager).getAllNotifications().get(0);
        assertEquals("새 수거 신청이 도착했습니다", notification.extras.getString(Notification.EXTRA_TITLE));
        assertNotNull(notification.contentIntent);
        assertEquals(MainActivity.class.getName(), shadowOf(notification.contentIntent).getSavedIntent().getComponent().getClassName());
        if (Build.VERSION.SDK_INT >= 26) {
            assertEquals(PickupAlerts.CHANNEL_ID, notification.getChannelId());
            var channel = manager.getNotificationChannel(PickupAlerts.CHANNEL_ID);
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.getImportance());
            assertEquals(PickupAlerts.sound(context), channel.getSound());
            assertEquals(AudioAttributes.USAGE_NOTIFICATION, channel.getAudioAttributes().getUsage());
            assertTrue(channel.shouldVibrate());
            assertFalse(channel.canBypassDnd());
        } else {
            assertEquals(PickupAlerts.sound(context), notification.sound);
            assertTrue(notification.vibrate.length > 0);
        }
    }

    @Test public void testNotificationAndSettingsUseSameChannel() {
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(PickupAlerts.notifyRequest(context, true));
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        assertEquals("새 신청 알림 테스트", shadowOf(manager).getAllNotifications().get(0).extras.getString(Notification.EXTRA_TITLE));
        var settings = PickupAlerts.settingsIntent(context);
        if (Build.VERSION.SDK_INT >= 26) {
            assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, settings.getAction());
            assertEquals(PickupAlerts.CHANNEL_ID, settings.getStringExtra(Settings.EXTRA_CHANNEL_ID));
        } else assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.getAction());
    }
}

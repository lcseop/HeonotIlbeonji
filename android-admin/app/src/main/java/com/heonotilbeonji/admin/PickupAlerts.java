package com.heonotilbeonji.admin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.core.app.NotificationManagerCompat;

final class PickupAlerts {
    // A new channel is needed because Android keeps the original channel's sound immutable.
    static final String CHANNEL_ID = "pickup_requests_chime";
    private static final long[] VIBRATION = {0, 350, 160, 350};

    static Uri sound(Context context) {
        // A resource name stays stable when resource numeric IDs change in later updates.
        return Uri.parse("android.resource://" + context.getPackageName() + "/raw/pickup_chime");
    }

    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "새 수거 신청 · 띵동", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("새 신청이 오면 띵동 소리와 진동으로 알려드립니다.");
        channel.setSound(sound(context), new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        channel.enableVibration(true);
        channel.setVibrationPattern(VIBRATION);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        manager.createNotificationChannel(channel);
    }

    static boolean notifyRequest(Context context, boolean test) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL_ID).getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        Intent open = new Intent(context, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID) : new Notification.Builder(context);
        builder.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(test ? "새 신청 알림 테스트" : "새 수거 신청이 도착했습니다")
                .setContentText(test ? "이 소리로 새 신청을 알려드립니다." : "신청함을 열어 내용을 확인해 주세요.")
                .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true).setContentIntent(pending).setPriority(Notification.PRIORITY_HIGH);
        if (Build.VERSION.SDK_INT < 26) builder.setSound(sound(context)).setVibrate(VIBRATION);
        try {
            manager.notify(test ? 42 : (int) (System.currentTimeMillis() & 0x7fffffff), builder.build());
            return true;
        } catch (SecurityException denied) { return false; }
    }

    static Intent settingsIntent(Context context) {
        ensureChannel(context);
        if (Build.VERSION.SDK_INT >= 26) return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID);
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.getPackageName()));
    }
}

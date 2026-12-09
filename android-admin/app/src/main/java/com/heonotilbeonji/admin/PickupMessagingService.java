package com.heonotilbeonji.admin;


import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

public final class PickupMessagingService extends FirebaseMessagingService {

    @Override public void onMessageReceived(RemoteMessage message) {
        if (!"pickup_request".equals(message.getData().get("type"))) return;
        PickupWidgetProvider.requestRefresh(this);

        PickupAlerts.notifyRequest(this, false);
    }

    @Override public void onNewToken(String token) {
        super.onNewToken(token);
        String session = getSharedPreferences("admin", MODE_PRIVATE).getString("session", "");
        if (session == null || session.isEmpty()) return;
        try {
            ApiClient.request(this, "POST", "/api/admin/native-device", new JSONObject().put("token", token), session);
        } catch (Exception ignored) {
            // The next app launch retries registration after login.
        }
    }
}

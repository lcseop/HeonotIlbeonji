package com.heonotilbeonji.admin;

import android.content.Context;

import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class ApiClient {
    static final class ApiException extends Exception {
        final int status;
        ApiException(int status, String message) { super(message); this.status = status; }
    }

    private ApiClient() {}

    static JSONObject request(Context context, String method, String path, JSONObject payload, String token) throws Exception {
        if (token != null && !token.isEmpty() && !token.startsWith("device.")
                && !path.equals("/api/admin/native-login") && !path.equals("/api/admin/native-session")) {
            synchronized (ApiClient.class) {
                android.content.SharedPreferences preferences = context.getSharedPreferences("admin", Context.MODE_PRIVATE);
                String saved = preferences.getString("session", "");
                if (saved.startsWith("device.")) token = saved;
                else if (saved.equals(token)) {
                    String upgraded = request(context, "POST", "/api/admin/native-session", new JSONObject(), token).getString("token");
                    if (!upgraded.startsWith("device.")) throw new Exception("로그인 유지 정보를 확인하지 못했습니다.");
                    // Do not restore a login if the owner logged out during the request.
                    if (!token.equals(preferences.getString("session", ""))) throw new ApiException(401, "다시 로그인해 주세요.");
                    preferences.edit().putString("session", upgraded).apply();
                    token = upgraded;
                }
            }
        }
        String base = context.getSharedPreferences("admin", Context.MODE_PRIVATE)
                .getString("api_base_url", BuildConfig.API_BASE_URL).replaceAll("/+$", "");
        HttpURLConnection connection = (HttpURLConnection) new URL(base + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(path.equals("/api/admin/native-metal-prices") ? 20000 : 12000);
        connection.setRequestProperty("Accept", "application/json");
        if (token != null && !token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
        if (payload != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] data = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) { out.write(data); }
        }
        try {
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            StringBuilder body = new StringBuilder();
            if (stream != null) try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
            }
            JSONObject result = body.length() == 0 ? new JSONObject() : new JSONObject(body.toString());
            if (status >= 400) throw new ApiException(status, result.optString("message", "서버에 연결하지 못했습니다."));
            return result;
        } finally { connection.disconnect(); }
    }
}

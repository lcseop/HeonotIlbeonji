package com.heonotilbeonji.admin;

import android.content.Context;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.Executors;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 35})
public class PersistentLoginTest {
    @Test public void existingLoginIsUpgradedOnceAndReusedAfterRestart() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var preferences = context.getSharedPreferences("admin", Context.MODE_PRIVATE);
        var worker = Executors.newSingleThreadExecutor();
        try (var server = new ServerSocket(0)) {
            server.setSoTimeout(10000);
            preferences.edit().putString("session", "legacy-test-credential")
                    .putString("api_base_url", "http://127.0.0.1:" + server.getLocalPort()).commit();
            var served = worker.submit(() -> {
                for (int i = 0; i < 3; i++) try (var socket = server.accept()) {
                    var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    String first = reader.readLine(), line, auth = ""; int length = 0;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        if (line.toLowerCase().startsWith("authorization:")) auth = line.substring(line.indexOf(':') + 1).trim();
                        if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                    }
                    for (int j = 0; j < length; j++) reader.read();
                    if (i == 0) {
                        assertTrue(first.contains("/api/admin/native-session"));
                        assertEquals("Bearer legacy-test-credential", auth);
                    } else {
                        assertTrue(first.contains("/api/admin/native-requests"));
                        assertEquals("Bearer device.test-persistent-credential", auth);
                    }
                    byte[] body = (i == 0 ? "{\"token\":\"device.test-persistent-credential\"}" : "{\"requests\":[]}").getBytes(StandardCharsets.UTF_8);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    socket.getOutputStream().write(body);
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            ApiClient.request(context, "GET", "/api/admin/native-requests", null, "legacy-test-credential");
            String restored = preferences.getString("session", "");
            assertEquals("device.test-persistent-credential", restored);
            ApiClient.request(context, "GET", "/api/admin/native-requests", null, restored);
            served.get(15, java.util.concurrent.TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); preferences.edit().clear().commit(); }
    }
}

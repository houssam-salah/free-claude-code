package com.aichat.mobile;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streams an HTTP POST response to JavaScript as it arrives.
 *
 * Runs outside the WebView, so provider APIs that send no CORS headers still work.
 * Events: chunk {id, text}, httpError {id, status, body}, failure {id, message}, end {id}.
 */
@CapacitorPlugin(name = "NativeStream")
public class NativeStreamPlugin extends Plugin {
    private static final int CONNECT_TIMEOUT_MS = 20_000;
    /** Max silence between bytes; slow local models can pause a long time. */
    private static final int READ_TIMEOUT_MS = 300_000;
    private static final int BUFFER_CHARS = 8_192;
    private static final int MAX_ERROR_BODY_CHARS = 64 * 1024;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, HttpURLConnection> active = new ConcurrentHashMap<>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();

    @PluginMethod
    public void start(PluginCall call) {
        String id = call.getString("id");
        String url = call.getString("url");
        String body = call.getString("body", "");
        JSObject headers = call.getObject("headers", new JSObject());

        if (id == null || id.isEmpty()) {
            call.reject("id is required");
            return;
        }
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            call.reject("url must start with http:// or https://");
            return;
        }

        executor.execute(() -> run(id, url, headers, body));
        call.resolve();
    }

    @PluginMethod
    public void cancel(PluginCall call) {
        String id = call.getString("id");
        if (id != null) {
            cancelled.add(id);
            HttpURLConnection connection = active.remove(id);
            if (connection != null) {
                // Unblocks the reader thread with an IOException.
                executor.execute(connection::disconnect);
            }
        }
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        for (HttpURLConnection connection : active.values()) {
            connection.disconnect();
        }
        active.clear();
        executor.shutdownNow();
    }

    private void run(String id, String url, JSObject headers, String body) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            active.put(id, connection);
            if (cancelled.contains(id)) {
                return;
            }
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                connection.setRequestProperty(key, headers.getString(key));
            }

            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                JSObject event = event(id);
                event.put("status", status);
                event.put("body", readLimited(connection.getErrorStream()));
                notify("httpError", id, event);
                return;
            }

            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                char[] buffer = new char[BUFFER_CHARS];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    if (cancelled.contains(id)) {
                        return;
                    }
                    if (read > 0) {
                        JSObject event = event(id);
                        event.put("text", new String(buffer, 0, read));
                        notify("chunk", id, event);
                    }
                }
            }
            notify("end", id, event(id));
        } catch (IOException | RuntimeException e) {
            JSObject event = event(id);
            String message = e.getMessage();
            event.put("message", message == null || message.isEmpty() ? e.getClass().getSimpleName() : message);
            notify("failure", id, event);
        } finally {
            active.remove(id);
            cancelled.remove(id);
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Cancelled streams stay silent: JavaScript already finished them. */
    private void notify(String name, String id, JSObject event) {
        if (!cancelled.contains(id)) {
            notifyListeners(name, event);
        }
    }

    private static JSObject event(String id) {
        JSObject event = new JSObject();
        event.put("id", id);
        return event;
    }

    private static String readLimited(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            char[] buffer = new char[BUFFER_CHARS];
            int read;
            while ((read = reader.read(buffer)) != -1 && text.length() < MAX_ERROR_BODY_CHARS) {
                text.append(buffer, 0, read);
            }
        }
        return text.toString();
    }
}

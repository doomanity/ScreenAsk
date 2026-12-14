package dev.screenask;

import android.graphics.Bitmap;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Blocking Messages API call. Run off the main thread. */
final class ClaudeClient {
    private static final String ENDPOINT = "https://api.anthropic.com/v1/messages";
    private static final int MAX_LONG_EDGE = 1920;
    private static final int MAX_TOKENS = 8192;

    static String ask(String apiKey, String model, String prompt, Bitmap screenshot)
            throws IOException, JSONException {
        JSONObject image = new JSONObject()
                .put("type", "image")
                .put("source", new JSONObject()
                        .put("type", "base64")
                        .put("media_type", "image/jpeg")
                        .put("data", encodeJpeg(screenshot)));
        JSONObject text = new JSONObject().put("type", "text").put("text", prompt);
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", MAX_TOKENS)
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "user")
                        .put("content", new JSONArray().put(image).put(text))));

        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection http = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        try {
            http.setConnectTimeout(20_000);
            http.setReadTimeout(180_000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("content-type", "application/json");
            http.setRequestProperty("x-api-key", apiKey);
            http.setRequestProperty("anthropic-version", "2023-06-01");
            http.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = http.getOutputStream()) {
                out.write(payload);
            }

            int status = http.getResponseCode();
            String response = readAll(status < 400 ? http.getInputStream() : http.getErrorStream());
            if (status != 200) throw new IOException("HTTP " + status + ": " + errorMessage(response));
            return parseAnswer(new JSONObject(response));
        } finally {
            http.disconnect();
        }
    }

    private static String parseAnswer(JSONObject response) throws JSONException {
        JSONArray content = response.getJSONArray("content");
        StringBuilder answer = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject block = content.getJSONObject(i);
            if ("text".equals(block.optString("type"))) answer.append(block.optString("text"));
        }
        String stopReason = response.optString("stop_reason");
        if ("max_tokens".equals(stopReason)) answer.append("\n\n[Answer cut off: token limit]");
        if (answer.length() == 0) return "No text returned (stop_reason: " + stopReason + ")";
        return answer.toString().trim();
    }

    private static String errorMessage(String response) {
        try {
            return new JSONObject(response).getJSONObject("error").getString("message");
        } catch (JSONException e) {
            return response.length() > 300 ? response.substring(0, 300) : response;
        }
    }

    private static String encodeJpeg(Bitmap source) throws IOException {
        Bitmap scaled = source;
        int longEdge = Math.max(source.getWidth(), source.getHeight());
        if (longEdge > MAX_LONG_EDGE) {
            float scale = (float) MAX_LONG_EDGE / longEdge;
            scaled = Bitmap.createScaledBitmap(source,
                    Math.round(source.getWidth() * scale),
                    Math.round(source.getHeight() * scale), true);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean ok = scaled.compress(Bitmap.CompressFormat.JPEG, 85, bytes);
        if (scaled != source) scaled.recycle();
        if (!ok) throw new IOException("Could not encode screenshot");
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) return "";
        try (InputStream in = stream) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) bytes.write(buffer, 0, read);
            return bytes.toString("UTF-8");
        }
    }
}

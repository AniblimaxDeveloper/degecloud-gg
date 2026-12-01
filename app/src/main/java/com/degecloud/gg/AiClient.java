package com.degecloud.gg;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class AiClient {

    interface Listener {
        void onDelta(String text);
    }

    static final class Call {
        private volatile HttpURLConnection conn;
        private volatile boolean cancelled;

        void cancel() {
            cancelled = true;
            HttpURLConnection c = conn;
            if (c != null) c.disconnect();
        }

        boolean isCancelled() {
            return cancelled;
        }
    }

    static final class Provider {
        final String id, name, type, url, defaultModel;
        final String[] models;

        Provider(String id, String name, String type, String url, String defaultModel, String... models) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.url = url;
            this.defaultModel = defaultModel;
            this.models = models;
        }
    }

    static final Provider[] PROVIDERS = {
            new Provider("deepseek", "DeepSeek", "openai",
                    "https://api.deepseek.com/chat/completions", "deepseek-chat",
                    "deepseek-chat", "deepseek-reasoner"),
            new Provider("openai", "OpenAI", "openai",
                    "https://api.openai.com/v1/chat/completions", "gpt-4.1-mini",
                    "gpt-4.1", "gpt-4.1-mini", "gpt-4o", "gpt-4o-mini"),
            new Provider("anthropic", "Claude", "anthropic",
                    "https://api.anthropic.com/v1/messages", "claude-sonnet-5-5",
                    "claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5"),
            new Provider("gemini", "Gemini", "gemini",
                    "https://generativelanguage.googleapis.com/v1beta/models/", "gemini-2.5-flash",
                    "gemini-2.5-flash", "gemini-2.5-pro"),
            new Provider("groq", "Groq", "openai",
                    "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile",
                    "llama-3.3-70b-versatile", "llama-3.1-8b-instant"),
            new Provider("openrouter", "OpenRouter", "openai",
                    "https://openrouter.ai/api/v1/chat/completions", "openrouter/auto",
                    "openrouter/auto")
    };

    static JSONObject msg(String role, String content) {
        JSONObject o = new JSONObject();
        try {
            o.put("role", role);
            o.put("content", content);
        } catch (Exception ignored) {
        }
        return o;
    }

    static String stream(Provider p, String key, String model, String system, JSONArray hist,
                         Call call, Listener listener) throws Exception {
        if (call.isCancelled()) return "";
        HttpURLConnection c;
        switch (p.type) {
            case "anthropic":
                c = open(p.url, anthropicBody(model, system, hist).toString(), call,
                        "x-api-key", key, "anthropic-version", "2023-06-01");
                break;
            case "gemini":
                c = open(p.url + model + ":streamGenerateContent?alt=sse",
                        geminiBody(system, hist).toString(), call, "x-goog-api-key", key);
                break;
            default:
                c = open(p.url, openAiBody(model, system, hist).toString(), call,
                        "Authorization", "Bearer " + key);
                break;
        }
        return readStream(p.type, c, call, listener);
    }

    private static JSONObject openAiBody(String model, String system, JSONArray hist) throws Exception {
        JSONArray msgs = new JSONArray();
        if (!system.isEmpty()) msgs.put(msg("system", system));
        for (int i = 0; i < hist.length(); i++) {
            JSONObject m = hist.getJSONObject(i);
            msgs.put(msg(m.getString("role"), m.getString("content")));
        }
        return new JSONObject().put("model", model).put("messages", msgs).put("stream", true);
    }

    private static JSONObject anthropicBody(String model, String system, JSONArray hist) throws Exception {
        JSONArray msgs = new JSONArray();
        for (int i = 0; i < hist.length(); i++) {
            JSONObject m = hist.getJSONObject(i);
            msgs.put(msg(m.getString("role"), m.getString("content")));
        }
        JSONObject body = new JSONObject()
                .put("model", model)
                .put("max_tokens", 8192)
                .put("stream", true)
                .put("messages", msgs);
        if (!system.isEmpty()) body.put("system", system);
        return body;
    }

    private static JSONObject geminiBody(String system, JSONArray hist) throws Exception {
        JSONArray contents = new JSONArray();
        for (int i = 0; i < hist.length(); i++) {
            JSONObject m = hist.getJSONObject(i);
            String role = "assistant".equals(m.getString("role")) ? "model" : "user";
            JSONObject part = new JSONObject().put("text", m.getString("content"));
            contents.put(new JSONObject().put("role", role).put("parts", new JSONArray().put(part)));
        }
        JSONObject body = new JSONObject().put("contents", contents);
        if (!system.isEmpty()) {
            body.put("systemInstruction", new JSONObject()
                    .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
        }
        return body;
    }

    private static HttpURLConnection open(String url, String body, Call call, String... headers) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        call.conn = c;
        c.setRequestMethod("POST");
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "text/event-stream");
        for (int i = 0; i + 1 < headers.length; i += 2) {
            c.setRequestProperty(headers[i], headers[i + 1]);
        }
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        if (code >= 400) {
            String err = errorBody(c);
            c.disconnect();
            throw new Exception("HTTP " + code + " - " + (err.length() > 300 ? err.substring(0, 300) : err));
        }
        return c;
    }

    private static String errorBody(HttpURLConnection c) {
        InputStream is = c.getErrorStream();
        if (is == null) return "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null && sb.length() < 600) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String readStream(String type, HttpURLConnection c, Call call, Listener listener) throws Exception {
        StringBuilder full = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (!call.isCancelled() && (line = r.readLine()) != null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) break;
                if (data.isEmpty()) continue;
                String piece = extract(type, data);
                if (piece != null && !piece.isEmpty()) {
                    full.append(piece);
                    listener.onDelta(piece);
                }
            }
        } catch (Exception e) {
            if (!call.isCancelled()) throw e;
        } finally {
            c.disconnect();
        }
        return full.toString();
    }

    private static String extract(String type, String data) throws Exception {
        JSONObject o = new JSONObject(data);
        JSONObject err = o.optJSONObject("error");
        if (err != null) throw new Exception(err.optString("message", data));

        switch (type) {
            case "anthropic": {
                if (!"content_block_delta".equals(o.optString("type"))) return null;
                JSONObject d = o.optJSONObject("delta");
                if (d == null || !"text_delta".equals(d.optString("type"))) return null;
                return d.optString("text");
            }
            case "gemini": {
                JSONArray cands = o.optJSONArray("candidates");
                if (cands == null || cands.length() == 0) return null;
                JSONObject content = cands.getJSONObject(0).optJSONObject("content");
                JSONArray parts = content == null ? null : content.optJSONArray("parts");
                if (parts == null) return null;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject part = parts.getJSONObject(i);
                    if (!part.optBoolean("thought", false)) sb.append(part.optString("text"));
                }
                return sb.toString();
            }
            default: {
                JSONArray ch = o.optJSONArray("choices");
                if (ch == null || ch.length() == 0) return null;
                JSONObject d = ch.getJSONObject(0).optJSONObject("delta");
                if (d == null || d.isNull("content")) return null;
                return d.optString("content");
            }
        }
    }
}

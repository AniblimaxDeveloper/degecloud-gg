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

    static final class Provider {
        final String id, name, type, url, defaultModel;

        Provider(String id, String name, String type, String url, String defaultModel) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.url = url;
            this.defaultModel = defaultModel;
        }
    }

    static final Provider[] PROVIDERS = {
            new Provider("deepseek", "DeepSeek", "openai",
                    "https://api.deepseek.com/chat/completions", "deepseek-chat"),
            new Provider("openai", "OpenAI", "openai",
                    "https://api.openai.com/v1/chat/completions", "gpt-4.1-mini"),
            new Provider("anthropic", "Claude", "anthropic",
                    "https://api.anthropic.com/v1/messages", "claude-sonnet-5-5"),
            new Provider("gemini", "Gemini", "gemini",
                    "https://generativelanguage.googleapis.com/v1beta/models/", "gemini-2.5-flash"),
            new Provider("groq", "Groq Llama", "openai",
                    "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
            new Provider("openrouter", "OpenRouter", "openai",
                    "https://openrouter.ai/api/v1/chat/completions", "openrouter/auto")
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

    static String ask(Provider p, String key, String model, String system, String historyJson) throws Exception {
        JSONArray hist = new JSONArray(historyJson);
        switch (p.type) {
            case "anthropic": return anthropic(p, key, model, system, hist);
            case "gemini":    return gemini(p, key, model, system, hist);
            default:          return openAi(p, key, model, system, hist);
        }
    }

    private static String openAi(Provider p, String key, String model, String system, JSONArray hist) throws Exception {
        JSONArray msgs = new JSONArray();
        if (!system.isEmpty()) msgs.put(msg("system", system));
        for (int i = 0; i < hist.length(); i++) {
            JSONObject m = hist.getJSONObject(i);
            msgs.put(msg(m.getString("role"), m.getString("content")));
        }
        JSONObject body = new JSONObject().put("model", model).put("messages", msgs);
        String res = post(p.url, body.toString(), "Authorization", "Bearer " + key);
        return new JSONObject(res).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content", "");
    }

    private static String anthropic(Provider p, String key, String model, String system, JSONArray hist) throws Exception {
        JSONArray msgs = new JSONArray();
        for (int i = 0; i < hist.length(); i++) {
            JSONObject m = hist.getJSONObject(i);
            msgs.put(msg(m.getString("role"), m.getString("content")));
        }
        JSONObject body = new JSONObject().put("model", model).put("max_tokens", 8192).put("messages", msgs);
        if (!system.isEmpty()) body.put("system", system);
        String res = post(p.url, body.toString(), "x-api-key", key, "anthropic-version", "2023-06-01");
        JSONArray content = new JSONObject(res).getJSONArray("content");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject part = content.getJSONObject(i);
            if ("text".equals(part.optString("type"))) sb.append(part.optString("text"));
        }
        return sb.toString();
    }

    private static String gemini(Provider p, String key, String model, String system, JSONArray hist) throws Exception {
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
        String res = post(p.url + model + ":generateContent", body.toString(), "x-goog-api-key", key);
        JSONArray parts = new JSONObject(res).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
        return sb.toString();
    }

    private static String post(String url, String body, String... kv) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(180000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            for (int i = 0; i + 1 < kv.length; i += 2) c.setRequestProperty(kv[i], kv[i + 1]);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            String resp = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) {
                throw new Exception("HTTP " + code + " - " + (resp.length() > 400 ? resp.substring(0, 400) : resp));
            }
            return resp;
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }
}

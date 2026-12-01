package com.degecloud.gg;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class WebSearch {

    private WebSearch() {
    }

    static String search(String apiKey, String query) throws Exception {
        String url = "https://api.search.brave.com/res/v1/web/search?count=5&q="
                + URLEncoder.encode(query, "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("GET");
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("X-Subscription-Token", apiKey);
            int code = c.getResponseCode();
            if (code >= 400) throw new Exception("pencarian web HTTP " + code);

            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }

            JSONObject root = new JSONObject(sb.toString());
            JSONObject web = root.optJSONObject("web");
            if (web == null) return "";
            JSONArray results = web.optJSONArray("results");
            if (results == null) return "";

            StringBuilder out = new StringBuilder();
            for (int i = 0; i < results.length() && i < 5; i++) {
                JSONObject item = results.getJSONObject(i);
                out.append(i + 1).append(". ")
                        .append(clean(item.optString("title")))
                        .append(" (").append(item.optString("url")).append(")\n")
                        .append("   ").append(clean(item.optString("description"))).append('\n');
            }
            return out.toString();
        } finally {
            c.disconnect();
        }
    }

    private static String clean(String s) {
        return s.replaceAll("<[^>]+>", "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#x27;", "'")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim();
    }
}

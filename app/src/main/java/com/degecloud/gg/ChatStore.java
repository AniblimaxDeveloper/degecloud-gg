package com.degecloud.gg;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

final class ChatStore {

    static final class Chat {
        final String id;
        String title;
        long updated;
        final JSONArray messages;

        Chat(String id, String title, long updated, JSONArray messages) {
            this.id = id;
            this.title = title;
            this.updated = updated;
            this.messages = messages;
        }
    }

    private final File file;
    private final List<Chat> chats = new ArrayList<>();
    private String currentId;

    ChatStore(Context context) {
        file = new File(context.getFilesDir(), "chats.json");
        load();
        if (chats.isEmpty()) create();
    }

    Chat current() {
        for (Chat c : chats) {
            if (c.id.equals(currentId)) return c;
        }
        return chats.get(0);
    }

    List<Chat> sorted() {
        List<Chat> copy = new ArrayList<>(chats);
        Collections.sort(copy, (a, b) -> Long.compare(b.updated, a.updated));
        return copy;
    }

    Chat create() {
        Chat c = new Chat(UUID.randomUUID().toString(), "Chat baru", System.currentTimeMillis(), new JSONArray());
        chats.add(0, c);
        currentId = c.id;
        save();
        return c;
    }

    void select(String id) {
        for (Chat c : chats) {
            if (c.id.equals(id)) {
                currentId = id;
                save();
                return;
            }
        }
    }

    void delete(String id) {
        Iterator<Chat> it = chats.iterator();
        while (it.hasNext()) {
            if (it.next().id.equals(id)) it.remove();
        }
        if (chats.isEmpty()) {
            create();
            return;
        }
        currentId = current().id;
        save();
    }

    void clearAll() {
        chats.clear();
        create();
    }

    static String titleFrom(String text) {
        String t = text.replaceAll("\\s+", " ").trim();
        return t.length() > 36 ? t.substring(0, 36) + "..." : t;
    }

    void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Chat c : chats) {
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("title", c.title);
                o.put("updated", c.updated);
                o.put("messages", c.messages);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("current", currentId);
            root.put("chats", arr);
            byte[] data = root.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(data);
            }
        } catch (Exception ignored) {
        }
    }

    private void load() {
        try {
            if (!file.exists()) return;
            JSONObject root = new JSONObject(new String(readAll(file), StandardCharsets.UTF_8));
            JSONArray arr = root.optJSONArray("chats");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    JSONArray msgs = o.optJSONArray("messages");
                    chats.add(new Chat(
                            o.getString("id"),
                            o.optString("title", "Chat"),
                            o.optLong("updated", 0L),
                            msgs != null ? msgs : new JSONArray()));
                }
            }
            currentId = root.isNull("current") ? null : root.optString("current");
        } catch (Exception e) {
            chats.clear();
        }
    }

    private static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}

package com.degecloud.gg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    static final int BG = Color.parseColor("#0B0505");
    static final int SURFACE = Color.parseColor("#1A0E0E");
    static final int SURFACE2 = Color.parseColor("#2A1414");
    static final int RED = Color.parseColor("#E53935");
    static final int RED_DARK = Color.parseColor("#7F0F12");
    static final int TEXT = Color.parseColor("#F5F5F5");
    static final int MUTED = Color.parseColor("#A08C8C");
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final String DEFAULT_SYSTEM =
            "Kamu adalah Degecloud GG, AI all-rounder yang cerdas, akurat, dan profesional. "
            + "Berpikir kritis dan mendalam, jawab terstruktur, lengkap, dan tepat sasaran. "
            + "Gunakan bahasa yang sama dengan pengguna.";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private JSONArray history = new JSONArray();
    private int providerIndex;
    private boolean busy;
    private ScrollView scroll;
    private LinearLayout chatBox;
    private EditText input;
    private Button modelBtn, sendBtn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("degecloud", MODE_PRIVATE);
        providerIndex = prefs.getInt("provider", 0);
        if (providerIndex < 0 || providerIndex >= AiClient.PROVIDERS.length) providerIndex = 0;
        try {
            history = new JSONArray(prefs.getString("history", "[]"));
        } catch (Exception e) {
            history = new JSONArray();
        }
        buildUi();
        redraw();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(10), dp(10), dp(10));
        top.setBackgroundColor(SURFACE);

        TextView title = text("Degecloud GG", 20, RED);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f));

        modelBtn = button(AiClient.PROVIDERS[providerIndex].name, SURFACE2, TEXT);
        modelBtn.setOnClickListener(v -> pickProvider());
        top.addView(modelBtn);

        Button settings = button("Atur", SURFACE2, TEXT);
        settings.setOnClickListener(v -> openSettings());
        top.addView(settings);
        root.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new ScrollView(this);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatBox.setPadding(dp(10), dp(8), dp(10), dp(8));
        scroll.addView(chatBox);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        bar.setBackgroundColor(SURFACE);

        input = new EditText(this);
        input.setHint("Tulis pesan...");
        input.setHintTextColor(MUTED);
        input.setTextColor(TEXT);
        input.setBackgroundColor(SURFACE2);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setMaxLines(5);
        bar.addView(input, new LinearLayout.LayoutParams(0, WRAP, 1f));

        sendBtn = button("Kirim", RED, Color.WHITE);
        sendBtn.setOnClickListener(v -> send());
        bar.addView(sendBtn);
        root.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        setContentView(root);
    }

    private void send() {
        final String prompt = input.getText().toString().trim();
        if (prompt.isEmpty() || busy) return;

        final AiClient.Provider p = AiClient.PROVIDERS[providerIndex];
        final String key = prefs.getString("key_" + p.id, "").trim();
        if (key.isEmpty()) {
            toast("Isi API key " + p.name + " dulu di menu Atur");
            openSettings();
            return;
        }
        String m = prefs.getString("model_" + p.id, "").trim();
        if (m.isEmpty()) m = p.defaultModel;
        final String model = m;
        final String system = prefs.getString("system", DEFAULT_SYSTEM).trim();

        history.put(AiClient.msg("user", prompt));
        input.setText("");
        busy = true;
        sendBtn.setEnabled(false);
        redraw();
        final String ctx = history.toString();

        worker.execute(() -> {
            String reply = null, error = null;
            try {
                reply = AiClient.ask(p, key, model, system, ctx);
            } catch (Exception e) {
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            final String r = reply, err = error;
            ui.post(() -> onReply(r, err, prompt));
        });
    }

    private void onReply(String reply, String error, String userText) {
        busy = false;
        sendBtn.setEnabled(true);
        if (reply != null) {
            history.put(AiClient.msg("assistant", reply));
        } else {
            if (history.length() > 0) history.remove(history.length() - 1);
            input.setText(userText);
            input.setSelection(userText.length());
            toast("Gagal: " + error);
        }
        prefs.edit().putString("history", history.toString()).apply();
        redraw();
    }

    private void redraw() {
        chatBox.removeAllViews();
        if (history.length() == 0) {
            TextView hi = text("Halo, saya Degecloud GG.\n\nPilih model di kanan atas, lalu isi API key lewat menu Atur. "
                    + "Saya siap membantu coding, riset, menulis, analisis, terjemahan, dan penalaran mendalam.", 15, MUTED);
            hi.setPadding(dp(8), dp(24), dp(8), dp(8));
            chatBox.addView(hi);
        }
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            if (m != null) bubble(m.optString("role"), m.optString("content"));
        }
        if (busy) bubble("assistant", "Sedang berpikir...");
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void bubble(String role, String content) {
        boolean me = "user".equals(role);
        TextView t = text(content, 15, TEXT);
        t.setTextIsSelectable(true);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(me ? RED_DARK : SURFACE2);
        t.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.gravity = me ? Gravity.END : Gravity.START;
        lp.setMargins(me ? dp(56) : 0, dp(6), me ? 0 : dp(56), dp(6));
        chatBox.addView(t, lp);
    }

    private void pickProvider() {
        String[] names = new String[AiClient.PROVIDERS.length];
        for (int i = 0; i < names.length; i++) names[i] = AiClient.PROVIDERS[i].name;
        new AlertDialog.Builder(this)
                .setTitle("Pilih model AI")
                .setSingleChoiceItems(names, providerIndex, (d, which) -> {
                    providerIndex = which;
                    prefs.edit().putInt("provider", which).apply();
                    modelBtn.setText(names[which]);
                    d.dismiss();
                })
                .show();
    }

    private void openSettings() {
        final AiClient.Provider p = AiClient.PROVIDERS[providerIndex];
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);

        final EditText keyEt = field("API key " + p.name, prefs.getString("key_" + p.id, ""), 1);
        final EditText modelEt = field("Nama model", prefs.getString("model_" + p.id, p.defaultModel), 1);
        final EditText sysEt = field("Karakter AI (system prompt)", prefs.getString("system", DEFAULT_SYSTEM), 5);
        form.addView(keyEt);
        form.addView(modelEt);
        form.addView(sysEt);

        new AlertDialog.Builder(this)
                .setTitle("Pengaturan " + p.name)
                .setView(form)
                .setPositiveButton("Simpan", (d, w) -> {
                    prefs.edit()
                            .putString("key_" + p.id, keyEt.getText().toString().trim())
                            .putString("model_" + p.id, modelEt.getText().toString().trim())
                            .putString("system", sysEt.getText().toString().trim())
                            .apply();
                    toast("Pengaturan tersimpan");
                })
                .setNeutralButton("Hapus chat", (d, w) -> {
                    if (busy) {
                        toast("Tunggu jawaban selesai dulu");
                        return;
                    }
                    history = new JSONArray();
                    prefs.edit().putString("history", "[]").apply();
                    redraw();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private EditText field(String hint, String value, int lines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setMinLines(lines);
        e.setMaxLines(lines > 1 ? 8 : 1);
        return e;
    }

    private Button button(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setBackgroundColor(bg);
        return b;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

package com.degecloud.gg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final int BG = Color.parseColor("#0B0505");
    static final int SURFACE = Color.parseColor("#1A0E0E");
    static final int SURFACE2 = Color.parseColor("#2A1414");
    static final int CODE_BG = Color.parseColor("#120707");
    static final int RED = Color.parseColor("#E53935");
    static final int RED_DARK = Color.parseColor("#7F0F12");
    static final int TEXT = Color.parseColor("#F5F5F5");
    static final int MUTED = Color.parseColor("#A08C8C");
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final int REQ_VOICE = 101;
    static final int REQ_IMAGE = 102;

    static final String DEFAULT_SYSTEM =
            "Kamu adalah Degecloud GG, AI all-rounder yang cerdas, akurat, dan profesional. "
            + "Berpikir kritis dan mendalam, jawab terstruktur, lengkap, dan tepat sasaran. "
            + "Gunakan bahasa yang sama dengan pengguna. Jika informasi mungkin sudah berubah, nyatakan batasnya dengan jujur.";

    static final String DEEP_HINT =
            "Mode penalaran mendalam aktif: pecah masalah menjadi bagian kecil, periksa asumsi, "
            + "pertimbangkan alternatif, lalu beri kesimpulan yang jelas beserta tingkat keyakinannya.";

    static final String[] LEN_NAMES = {"Ringkas", "Standar", "Detail"};
    static final String[] FONT_NAMES = {"Kecil", "Sedang", "Besar"};
    static final int[] FONT_SP = {14, 15, 17};

    static final String[] TIPS = {
            "Jelaskan konsep blockchain dengan analogi sederhana",
            "Buatkan rencana belajar coding 30 hari untuk pemula",
            "Analisis kelebihan dan risiko pindah kerja ke startup",
            "Tulis kode Python untuk merapikan file di folder Download"
    };

    static final String[][] CHARACTERS = {
            {"Umum", DEFAULT_SYSTEM},
            {"Coder senior", "Kamu adalah senior software engineer. Berikan kode lengkap yang siap dijalankan, "
                    + "disertai penjelasan singkat dan catatan risiko. Gunakan bahasa pengguna."},
            {"Analis kritis", "Kamu analis kritis. Pisahkan fakta, asumsi, dan opini. Uji logika, sebut batasan, "
                    + "lalu beri kesimpulan beserta tingkat keyakinan."},
            {"Penerjemah", "Kamu penerjemah profesional. Terjemahkan dengan makna dan nada yang tepat. "
                    + "Jika ada istilah ambigu, beri catatan singkat."},
            {"Penulis", "Kamu penulis profesional. Tulis dengan gaya jelas dan rapi sesuai target pembaca. "
                    + "Berikan beberapa opsi jika diminta."},
            {"Tutor", "Kamu tutor yang sabar. Jelaskan dari dasar, pakai contoh konkret, lalu beri latihan singkat."}
    };

    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private ChatStore store;
    private int providerIndex;

    private boolean busy;
    private boolean pendingFresh;
    private String pendingText = "";
    private String pendingImg;
    private AiClient.Call activeCall;
    private StringBuilder streamBuf = new StringBuilder();
    private TextView streamingView;

    private TextToSpeech tts;
    private boolean ttsReady;

    private ScrollView scroll;
    private LinearLayout chatBox, attachRow;
    private TextView titleView, subtitleView, attachText;
    private ImageView attachThumb;
    private EditText input;
    private Button sendBtn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("degecloud", MODE_PRIVATE);
        providerIndex = prefs.getInt("provider", 0);
        if (providerIndex < 0 || providerIndex >= AiClient.PROVIDERS.length) providerIndex = 0;
        store = new ChatStore(this);
        buildUi();
        initTts();
        cleanupImages();
        refresh();
    }

    @Override
    protected void onDestroy() {
        if (activeCall != null) activeCall.cancel();
        worker.shutdownNow();
        io.shutdownNow();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQ_VOICE) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                input.setText(results.get(0));
                input.setSelection(input.getText().length());
            }
        } else if (requestCode == REQ_IMAGE && data.getData() != null) {
            final Uri uri = data.getData();
            io.execute(() -> {
                try {
                    final String name = Media.saveImage(this, uri);
                    ui.post(() -> {
                        pendingImg = name;
                        updateAttach();
                    });
                } catch (Exception e) {
                    final String reason = e.getMessage() != null ? e.getMessage() : "tidak diketahui";
                    ui.post(() -> toast("Gambar gagal: " + reason));
                }
            });
        }
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS || tts == null) return;
            int r = tts.setLanguage(new Locale("id", "ID"));
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.getDefault());
            }
            ttsReady = true;
        });
    }

    private void cleanupImages() {
        final Set<String> keep = new HashSet<>();
        for (ChatStore.Chat c : store.sorted()) {
            for (int i = 0; i < c.messages.length(); i++) {
                JSONObject m = c.messages.optJSONObject(i);
                if (m == null) continue;
                String img = m.optString("img", "");
                if (!img.isEmpty()) keep.add(img);
            }
        }
        io.execute(() -> Media.cleanup(this, keep));
    }

    private void buildUi() {
        LinearLayout root = vertical();
        root.setBackgroundColor(BG);

        LinearLayout top = row();
        top.setPadding(dp(8), dp(8), dp(8), dp(8));
        top.setBackgroundColor(SURFACE);
        top.addView(button("Riwayat", SURFACE2, TEXT, v -> showHistory()));

        LinearLayout titles = vertical();
        titles.setPadding(dp(8), 0, dp(8), 0);
        titleView = text("", 16, TEXT);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        subtitleView = text("", 12, MUTED);
        subtitleView.setMaxLines(1);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleView);
        titles.addView(subtitleView);
        titles.setOnClickListener(v -> pickProvider());
        titles.setOnLongClickListener(v -> {
            renameChat();
            return true;
        });
        top.addView(titles, new LinearLayout.LayoutParams(0, WRAP, 1f));

        top.addView(button("Baru", SURFACE2, TEXT, v -> newChat()));
        top.addView(button("Atur", SURFACE2, TEXT, v -> openSettings()));
        root.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new ScrollView(this);
        chatBox = vertical();
        chatBox.setPadding(dp(10), dp(8), dp(10), dp(8));
        scroll.addView(chatBox);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        attachRow = row();
        attachRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        attachRow.setBackgroundColor(SURFACE);
        attachThumb = new ImageView(this);
        attachThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        attachRow.addView(attachThumb, new LinearLayout.LayoutParams(dp(48), dp(48)));
        attachText = text("", 13, MUTED);
        attachText.setPadding(dp(10), 0, 0, 0);
        attachRow.addView(attachText, new LinearLayout.LayoutParams(0, WRAP, 1f));
        attachRow.setOnClickListener(v -> {
            pendingImg = null;
            updateAttach();
        });
        attachRow.setVisibility(View.GONE);
        root.addView(attachRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout bar = row();
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        bar.setBackgroundColor(SURFACE);
        bar.addView(button("Foto", SURFACE2, TEXT, v -> pickImage()));
        bar.addView(button("Suara", SURFACE2, TEXT, v -> startVoice()));

        input = new EditText(this);
        input.setHint("Tulis pesan...");
        input.setHintTextColor(MUTED);
        input.setTextColor(TEXT);
        input.setBackground(rounded(SURFACE2, 12));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setMaxLines(6);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        ilp.setMargins(dp(6), 0, dp(6), 0);
        bar.addView(input, ilp);

        sendBtn = button("Kirim", RED, Color.WHITE, v -> onSendTapped());
        bar.addView(sendBtn);
        root.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        setContentView(root);
    }

    private void onSendTapped() {
        if (busy) {
            if (activeCall != null) activeCall.cancel();
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty() && pendingImg == null) return;
        sendPrompt(text);
    }

    private void sendPrompt(String text) {
        if (busy) return;
        AiClient.Provider p = provider();
        if (prefs.getString("key_" + p.id, "").trim().isEmpty()) {
            toast("Isi API key " + p.name + " dulu di menu Atur");
            openSettings();
            return;
        }
        if ("custom".equals(p.id) && urlFor(p).isEmpty()) {
            toast("Isi Base URL Kustom dulu di menu Atur");
            openSettings();
            return;
        }
        if (modelFor(p).isEmpty()) {
            toast("Isi nama model dulu di menu Atur");
            openSettings();
            return;
        }
        if (pendingImg != null && !p.vision) {
            toast("Provider ini belum mendukung gambar. Ganti ke OpenAI, Claude, Gemini, OpenRouter, atau Kustom.");
            return;
        }

        ChatStore.Chat chat = store.current();
        chat.messages.put(newMsg("user", text, pendingImg));
        if (chat.messages.length() == 1) {
            chat.title = ChatStore.titleFrom(text.isEmpty() ? "Gambar" : text);
        }
        chat.updated = System.currentTimeMillis();
        store.save();

        pendingText = text;
        pendingImg = null;
        input.setText("");
        startCompletion(true);
    }

    private void regenerate() {
        if (busy) return;
        ChatStore.Chat chat = store.current();
        int n = chat.messages.length();
        if (n == 0) return;
        JSONObject last = chat.messages.optJSONObject(n - 1);
        if (last != null && "assistant".equals(last.optString("role"))) {
            chat.messages.remove(n - 1);
            store.save();
        }
        if (chat.messages.length() == 0) return;
        startCompletion(false);
    }

    private void editMessage(int index) {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        ChatStore.Chat chat = store.current();
        JSONObject m = chat.messages.optJSONObject(index);
        if (m == null) return;
        String text = m.optString("content");
        String img = m.optString("img", "");

        while (chat.messages.length() > index) {
            chat.messages.remove(chat.messages.length() - 1);
        }
        if (chat.messages.length() == 0) chat.title = "Chat baru";
        chat.updated = System.currentTimeMillis();
        store.save();

        pendingImg = img.isEmpty() ? null : img;
        input.setText(text);
        input.setSelection(text.length());
        refresh();
        toast("Pesan dimuat. Ubah lalu kirim.");
    }

    private void startCompletion(boolean fresh) {
        final ChatStore.Chat chat = store.current();
        final AiClient.Provider p = provider();
        final String key = prefs.getString("key_" + p.id, "").trim();
        final String model = modelFor(p);
        final String url = urlFor(p);
        final List<AiClient.Turn> turns = buildTurns(chat, p);
        final String lastText = lastUserText(chat);
        final String bKey = braveKey();
        final boolean doWeb = webOn() && !lastText.trim().isEmpty();
        final String baseSystem = buildSystem();
        final AiClient.Call call = new AiClient.Call();

        activeCall = call;
        busy = true;
        pendingFresh = fresh;
        streamBuf = new StringBuilder();
        setBusyUi(true);
        redraw();

        worker.execute(() -> {
            String system = baseSystem;
            try {
                if (doWeb) {
                    try {
                        String found = WebSearch.search(bKey, cut(lastText, 300));
                        if (!found.isEmpty()) {
                            system = baseSystem
                                    + "\n\nHasil pencarian web terbaru. Pakai sebagai rujukan dan sebut sumbernya bila relevan:\n"
                                    + found;
                        }
                    } catch (Exception e) {
                        ui.post(() -> toast("Pencarian web gagal, jawaban tanpa web"));
                    }
                }
                String full = AiClient.stream(p, url, key, model, system, turns, call,
                        delta -> ui.post(() -> onDelta(delta)));
                ui.post(() -> onDone(chat, full, call, null));
            } catch (Exception e) {
                ui.post(() -> onDone(chat, null, call, e));
            }
        });
    }

    private void onDelta(String d) {
        if (!busy) return;
        streamBuf.append(d);
        if (streamingView != null) {
            streamingView.setText(streamBuf.toString());
            scrollDown();
        }
    }

    private void onDone(ChatStore.Chat chat, String full, AiClient.Call call, Exception err) {
        busy = false;
        activeCall = null;
        streamingView = null;

        if (err != null && !call.isCancelled()) {
            if (pendingFresh && chat.messages.length() > 0) {
                JSONObject last = chat.messages.optJSONObject(chat.messages.length() - 1);
                String img = last == null ? "" : last.optString("img", "");
                chat.messages.remove(chat.messages.length() - 1);
                input.setText(pendingText);
                input.setSelection(pendingText.length());
                pendingImg = img.isEmpty() ? null : img;
            }
            toast("Gagal: " + (err.getMessage() != null ? err.getMessage() : err.toString()));
        } else {
            String reply = full == null ? "" : full.trim();
            if (!reply.isEmpty()) chat.messages.put(newMsg("assistant", reply, null));
            chat.updated = System.currentTimeMillis();
        }
        store.save();
        setBusyUi(false);
        refresh();
    }

    private void setBusyUi(boolean b) {
        sendBtn.setText(b ? "Stop" : "Kirim");
        sendBtn.setBackground(rounded(b ? SURFACE2 : RED, 10));
    }

    private void refresh() {
        updateHeader();
        redraw();
        updateAttach();
    }

    private void updateHeader() {
        AiClient.Provider p = provider();
        String model = modelFor(p);
        titleView.setText(store.current().title);
        subtitleView.setText(p.name + " | " + (model.isEmpty() ? "model belum diatur" : model)
                + (webOn() ? " | web" : ""));
    }

    private void updateAttach() {
        if (pendingImg == null) {
            attachRow.setVisibility(View.GONE);
            return;
        }
        attachThumb.setImageBitmap(Media.thumb(this, pendingImg, 160));
        attachText.setText("Gambar siap dikirim. Ketuk baris ini untuk membatalkan.");
        attachRow.setVisibility(View.VISIBLE);
    }

    private void redraw() {
        chatBox.removeAllViews();
        streamingView = null;
        JSONArray msgs = store.current().messages;
        if (msgs.length() == 0 && !busy) addWelcome();

        int lastAssistant = -1;
        for (int i = msgs.length() - 1; i >= 0; i--) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && "assistant".equals(m.optString("role"))) {
                lastAssistant = i;
                break;
            }
        }
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null) addMessage(i, m, i == lastAssistant && !busy);
        }
        if (busy) addPending();
        scrollDown();
    }

    private void addWelcome() {
        TextView t = text("Halo, saya Degecloud GG. Pilih model dengan menekan nama model di atas, "
                + "isi API key lewat Atur, lalu mulai chat. Kamu bisa melampirkan foto, memakai suara, "
                + "dan mengaktifkan pencarian web. Coba salah satu contoh berikut:", 15, MUTED);
        t.setPadding(dp(4), dp(16), dp(4), dp(12));
        chatBox.addView(t);
        for (final String tip : TIPS) {
            Button b = button(tip, SURFACE2, TEXT, v -> sendPrompt(tip));
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(dp(14), dp(12), dp(14), dp(12));
            chatBox.addView(b, lp(MATCH, WRAP, dp(4)));
        }
    }

    private void addPending() {
        LinearLayout bubble = bubbleBox(false);
        streamingView = text(streamBuf.length() == 0 ? "Sedang berpikir..." : streamBuf.toString(),
                bodySp(), TEXT);
        bubble.addView(streamingView);
        chatBox.addView(bubble, bubbleParams(false));
    }

    private void addMessage(final int index, JSONObject m, boolean canRegen) {
        String role = m.optString("role");
        final String content = m.optString("content");
        String img = m.optString("img", "");
        boolean me = "user".equals(role);

        LinearLayout bubble = bubbleBox(me);
        if (me) {
            if (!img.isEmpty()) bubble.addView(imageView(img), imageParams());
            if (!content.isEmpty()) {
                TextView t = text(content, bodySp(), TEXT);
                t.setTextIsSelectable(true);
                bubble.addView(t);
            }
            if (!busy) {
                LinearLayout actions = row();
                actions.setGravity(Gravity.END);
                actions.addView(smallButton("Salin", v -> copyText(content)));
                actions.addView(smallButton("Edit", v -> editMessage(index)));
                bubble.addView(actions, lp(MATCH, WRAP, dp(2)));
            }
        } else {
            renderRich(bubble, content);
            LinearLayout actions = row();
            actions.setGravity(Gravity.END);
            actions.addView(smallButton("Dengarkan", v -> speak(content)));
            actions.addView(smallButton("Salin", v -> copyText(content)));
            if (canRegen) actions.addView(smallButton("Ulangi", v -> regenerate()));
            bubble.addView(actions, lp(MATCH, WRAP, dp(2)));
        }
        chatBox.addView(bubble, bubbleParams(me));
    }

    private LinearLayout bubbleBox(boolean me) {
        LinearLayout b = vertical();
        b.setBackground(rounded(me ? RED_DARK : SURFACE2, 14));
        b.setPadding(dp(12), dp(10), dp(12), dp(6));
        return b;
    }

    private LinearLayout.LayoutParams bubbleParams(boolean me) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(me ? WRAP : MATCH, WRAP);
        p.gravity = me ? Gravity.END : Gravity.START;
        p.setMargins(me ? dp(48) : 0, dp(6), me ? 0 : dp(24), dp(6));
        return p;
    }

    private LinearLayout.LayoutParams imageParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(220), WRAP);
        p.setMargins(0, 0, 0, dp(6));
        return p;
    }

    private ImageView imageView(String name) {
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(Media.thumb(this, name, 480));
        return iv;
    }

    private void renderRich(LinearLayout parent, String src) {
        String[] parts = src.split("```", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i % 2 == 1) {
                addCode(parent, codeBody(parts[i]));
            } else if (!parts[i].trim().isEmpty()) {
                TextView t = text("", bodySp(), TEXT);
                t.setText(markdown(parts[i].trim()));
                t.setTextIsSelectable(true);
                t.setLineSpacing(dp(2), 1f);
                parent.addView(t);
            }
        }
    }

    private void addCode(LinearLayout parent, final String code) {
        LinearLayout box = vertical();
        box.setBackground(rounded(CODE_BG, 10));
        box.setPadding(dp(8), dp(4), dp(8), dp(8));

        LinearLayout head = row();
        head.addView(text("kode", 12, MUTED), new LinearLayout.LayoutParams(0, WRAP, 1f));
        head.addView(smallButton("Salin", v -> copyText(code)));
        box.addView(head);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        TextView t = text(code, 13, TEXT);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        hs.addView(t);
        box.addView(hs);

        parent.addView(box, lp(MATCH, WRAP, dp(4)));
    }

    private static String codeBody(String part) {
        String code = part;
        int nl = part.indexOf('\n');
        if (nl >= 0 && part.substring(0, nl).trim().matches("[A-Za-z0-9+#._-]{0,20}")) {
            code = part.substring(nl + 1);
        }
        return code.replaceAll("\\s+$", "");
    }

    private static CharSequence markdown(String src) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = src.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            boolean heading = false;
            if (line.startsWith("#")) {
                line = line.replaceFirst("^#+\\s*", "");
                heading = true;
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                line = "\u2022 " + line.substring(2);
            }

            SpannableStringBuilder sb = new SpannableStringBuilder();
            Matcher m = BOLD.matcher(line);
            int last = 0;
            while (m.find()) {
                sb.append(line, last, m.start());
                int s = sb.length();
                sb.append(m.group(1));
                sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                last = m.end();
            }
            sb.append(line.substring(last));
            if (heading) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            out.append(sb);
            if (i < lines.length - 1) out.append('\n');
        }
        return out;
    }

    private void scrollDown() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void copyText(String t) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Degecloud GG", t));
        toast("Disalin");
    }

    private void speak(String content) {
        if (tts == null || !ttsReady) {
            toast("Suara jawaban belum siap");
            return;
        }
        String plain = content.replaceAll("(?s)```.*?```", " blok kode. ")
                .replaceAll("[*#`_>|]", " ");
        tts.stop();
        tts.speak(plain, TextToSpeech.QUEUE_FLUSH, null, "degecloud");
    }

    private void share(String text, String title) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(s, title));
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi untuk membagikan");
        }
    }

    private static String chatAsText(ChatStore.Chat c) {
        StringBuilder sb = new StringBuilder(c.title).append("\n\n");
        for (int i = 0; i < c.messages.length(); i++) {
            JSONObject m = c.messages.optJSONObject(i);
            if (m == null) continue;
            String who = "user".equals(m.optString("role")) ? "Saya" : "Degecloud GG";
            sb.append(who).append(":\n").append(m.optString("content"));
            if (!m.optString("img", "").isEmpty()) sb.append("\n[lampiran gambar]");
            sb.append("\n\n");
        }
        return sb.toString();
    }

    private void shareChat() {
        share(chatAsText(store.current()), "Bagikan chat");
    }

    private void exportAll() {
        StringBuilder sb = new StringBuilder();
        for (ChatStore.Chat c : store.sorted()) {
            sb.append(chatAsText(c)).append("==========\n\n");
        }
        share(sb.toString(), "Ekspor semua chat");
    }

    private void showHistory() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        LinearLayout box = vertical();
        box.setPadding(dp(12), dp(4), dp(12), 0);

        final EditText search = new EditText(this);
        search.setHint("Cari judul atau isi chat");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setSingleLine(true);
        box.addView(search);

        final LinearLayout list = vertical();
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, dp(360)));

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Riwayat chat")
                .setView(box)
                .setPositiveButton("Chat baru", (d, w) -> newChat())
                .setNegativeButton("Tutup", null)
                .create();

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                fillHistory(list, search, dlg);
            }
        });

        fillHistory(list, search, dlg);
        dlg.show();
    }

    private void fillHistory(LinearLayout list, EditText search, final AlertDialog dlg) {
        list.removeAllViews();
        final String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (final ChatStore.Chat c : store.sorted()) {
            if (!q.isEmpty() && !chatMatches(c, q)) continue;
            LinearLayout r = row();
            Button open = button(c.title + "  (" + c.messages.length() + " pesan)", SURFACE2, TEXT, v -> {
                store.select(c.id);
                dlg.dismiss();
                refresh();
            });
            open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            r.addView(open, new LinearLayout.LayoutParams(0, WRAP, 1f));
            r.addView(smallButton("Hapus", v -> confirmDeleteChat(c, list, search, dlg)));
            list.addView(r, lp(MATCH, WRAP, dp(3)));
        }
        if (list.getChildCount() == 0) {
            list.addView(text("Tidak ada chat yang cocok", 13, MUTED));
        }
    }

    private static boolean chatMatches(ChatStore.Chat c, String q) {
        if (c.title.toLowerCase(Locale.ROOT).contains(q)) return true;
        for (int i = 0; i < c.messages.length(); i++) {
            JSONObject m = c.messages.optJSONObject(i);
            if (m != null && m.optString("content").toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        return false;
    }

    private void confirmDeleteChat(final ChatStore.Chat c, final LinearLayout list,
                                   final EditText search, final AlertDialog dlg) {
        new AlertDialog.Builder(this)
                .setTitle("Hapus chat ini?")
                .setMessage("\"" + c.title + "\" akan dihapus permanen.")
                .setPositiveButton("Hapus", (d, w) -> {
                    store.delete(c.id);
                    refresh();
                    fillHistory(list, search, dlg);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void renameChat() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        final EditText et = new EditText(this);
        et.setText(store.current().title);
        et.setTextColor(TEXT);
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Ganti judul chat")
                .setView(et)
                .setPositiveButton("Simpan", (d, w) -> {
                    String t = et.getText().toString().trim();
                    if (t.isEmpty()) return;
                    store.current().title = t;
                    store.save();
                    refresh();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void newChat() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        if (store.current().messages.length() == 0) {
            toast("Chat ini sudah kosong");
            return;
        }
        store.create();
        pendingImg = null;
        refresh();
    }

    private void pickProvider() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        String[] names = new String[AiClient.PROVIDERS.length];
        for (int i = 0; i < names.length; i++) names[i] = AiClient.PROVIDERS[i].name;
        new AlertDialog.Builder(this)
                .setTitle("Pilih model AI")
                .setSingleChoiceItems(names, providerIndex, (d, which) -> {
                    providerIndex = which;
                    prefs.edit().putInt("provider", which).apply();
                    d.dismiss();
                    refresh();
                })
                .show();
    }

    private void openSettings() {
        final AiClient.Provider p = provider();
        LinearLayout form = vertical();
        form.setPadding(dp(20), dp(8), dp(20), dp(8));

        final EditText keyEt = field("API key " + p.name, prefs.getString("key_" + p.id, ""), 1);
        final EditText modelEt = field("Nama model", modelFor(p), 1);
        final EditText urlEt = field("https://domain/v1 (khusus Kustom)", prefs.getString("custom_url", ""), 1);
        final EditText sysEt = field("Karakter AI (system prompt)", prefs.getString("system", DEFAULT_SYSTEM), 4);
        final EditText braveEt = field("API key Brave Search (opsional)", prefs.getString("brave_key", ""), 1);
        final CheckBox deepCb = checkbox("Penalaran mendalam", prefs.getBoolean("deep", false));
        final CheckBox webCb = checkbox("Cari web otomatis", prefs.getBoolean("web", false));
        final int[] len = {prefs.getInt("length", 1)};
        final int[] font = {prefs.getInt("font", 1)};

        final Button lenBtn = smallButton("Panjang jawaban: " + LEN_NAMES[len[0]], null);
        lenBtn.setOnClickListener(v -> {
            len[0] = (len[0] + 1) % LEN_NAMES.length;
            lenBtn.setText("Panjang jawaban: " + LEN_NAMES[len[0]]);
        });
        final Button fontBtn = smallButton("Ukuran teks: " + FONT_NAMES[font[0]], null);
        fontBtn.setOnClickListener(v -> {
            font[0] = (font[0] + 1) % FONT_NAMES.length;
            fontBtn.setText("Ukuran teks: " + FONT_NAMES[font[0]]);
        });

        form.addView(label("API key " + p.name));
        form.addView(keyEt);
        form.addView(label("Model"));
        form.addView(modelEt);
        form.addView(smallButton("Pilih model preset", v -> pickPreset(p, modelEt)), lp(MATCH, WRAP, dp(4)));
        form.addView(label("Base URL Kustom"));
        form.addView(urlEt);
        form.addView(label("Karakter"));
        form.addView(sysEt);
        form.addView(smallButton("Pilih karakter preset", v -> pickCharacter(sysEt)), lp(MATCH, WRAP, dp(4)));
        form.addView(lenBtn, lp(MATCH, WRAP, dp(8)));
        form.addView(fontBtn, lp(MATCH, WRAP, dp(4)));
        form.addView(deepCb, lp(MATCH, WRAP, dp(4)));
        form.addView(label("Pencarian web"));
        form.addView(webCb);
        form.addView(braveEt);
        form.addView(smallButton("Bagikan chat aktif", v -> shareChat()), lp(MATCH, WRAP, dp(10)));
        form.addView(smallButton("Ekspor semua chat (teks)", v -> exportAll()), lp(MATCH, WRAP, dp(4)));
        form.addView(smallButton("Hapus semua chat", v -> confirmClearAll()), lp(MATCH, WRAP, dp(4)));

        ScrollView sv = new ScrollView(this);
        sv.addView(form);

        new AlertDialog.Builder(this)
                .setTitle("Pengaturan " + p.name)
                .setView(sv)
                .setPositiveButton("Simpan", (d, w) -> {
                    String sys = sysEt.getText().toString().trim();
                    prefs.edit()
                            .putString("key_" + p.id, keyEt.getText().toString().trim())
                            .putString("model_" + p.id, modelEt.getText().toString().trim())
                            .putString("custom_url", urlEt.getText().toString().trim())
                            .putString("system", sys.isEmpty() ? DEFAULT_SYSTEM : sys)
                            .putString("brave_key", braveEt.getText().toString().trim())
                            .putBoolean("deep", deepCb.isChecked())
                            .putBoolean("web", webCb.isChecked())
                            .putInt("length", len[0])
                            .putInt("font", font[0])
                            .apply();
                    refresh();
                    toast("Pengaturan tersimpan");
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void pickPreset(AiClient.Provider p, final EditText target) {
        if (p.models.length == 0) {
            toast("Tidak ada preset. Ketik nama model langsung.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Model " + p.name)
                .setItems(p.models, (d, which) -> target.setText(p.models[which]))
                .show();
    }

    private void pickCharacter(final EditText target) {
        String[] names = new String[CHARACTERS.length];
        for (int i = 0; i < names.length; i++) names[i] = CHARACTERS[i][0];
        new AlertDialog.Builder(this)
                .setTitle("Karakter AI")
                .setItems(names, (d, which) -> target.setText(CHARACTERS[which][1]))
                .show();
    }

    private void confirmClearAll() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Hapus semua chat?")
                .setMessage("Semua riwayat percakapan akan hilang permanen.")
                .setPositiveButton("Hapus semua", (d, w) -> {
                    store.clearAll();
                    pendingImg = null;
                    refresh();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void startVoice() {
        if (busy) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Bicara sekarang");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            toast("Input suara tidak tersedia di HP ini");
        }
    }

    private void pickImage() {
        if (busy) {
            toast("Tunggu jawaban selesai dulu");
            return;
        }
        if (!provider().vision) {
            toast("Provider ini belum mendukung gambar. Ganti ke OpenAI, Claude, Gemini, OpenRouter, atau Kustom.");
            return;
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Pilih gambar"), REQ_IMAGE);
        } catch (ActivityNotFoundException e) {
            toast("Pemilih gambar tidak tersedia");
        }
    }

    private String buildSystem() {
        String base = prefs.getString("system", DEFAULT_SYSTEM).trim();
        if (base.isEmpty()) base = DEFAULT_SYSTEM;
        String date = new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("id", "ID")).format(new Date());
        StringBuilder sb = new StringBuilder(base);
        sb.append("\n\nTanggal hari ini: ").append(date).append(".");
        if (prefs.getBoolean("deep", false)) sb.append("\n\n").append(DEEP_HINT);
        String len = lengthHint();
        if (!len.isEmpty()) sb.append("\n\n").append(len);
        return sb.toString();
    }

    private String lengthHint() {
        int l = prefs.getInt("length", 1);
        if (l == 0) return "Gaya jawaban: ringkas dan padat, fokus pada poin inti.";
        if (l == 2) return "Gaya jawaban: detail dan lengkap, sertakan contoh konkret dan langkah yang jelas.";
        return "";
    }

    private List<AiClient.Turn> buildTurns(ChatStore.Chat chat, AiClient.Provider p) {
        List<AiClient.Turn> out = new ArrayList<>();
        JSONArray msgs = chat.messages;
        int lastUser = -1;
        for (int i = msgs.length() - 1; i >= 0; i--) {
            JSONObject m = msgs.optJSONObject(i);
            if (m != null && "user".equals(m.optString("role"))) {
                lastUser = i;
                break;
            }
        }
        for (int i = 0; i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role");
            String text = m.optString("content");
            String img = m.optString("img", "");
            String b64 = null;
            if (!img.isEmpty()) {
                if (i == lastUser && p.vision) b64 = Media.base64(this, img);
                if (b64 == null) {
                    text = (text.isEmpty() ? "" : text + "\n") + "[Pesan ini sebelumnya berisi gambar]";
                }
            }
            if (b64 != null && text.isEmpty()) text = "Tolong jelaskan gambar ini.";
            out.add(new AiClient.Turn(role, text, b64, b64 == null ? null : "image/jpeg"));
        }
        return out;
    }

    private static String lastUserText(ChatStore.Chat chat) {
        for (int i = chat.messages.length() - 1; i >= 0; i--) {
            JSONObject m = chat.messages.optJSONObject(i);
            if (m != null && "user".equals(m.optString("role"))) return m.optString("content");
        }
        return "";
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private AiClient.Provider provider() {
        return AiClient.PROVIDERS[providerIndex];
    }

    private String modelFor(AiClient.Provider p) {
        String m = prefs.getString("model_" + p.id, "").trim();
        return m.isEmpty() ? p.defaultModel : m;
    }

    private String urlFor(AiClient.Provider p) {
        if (!"custom".equals(p.id)) return p.url;
        String base = prefs.getString("custom_url", "").trim();
        if (base.isEmpty()) return "";
        if (base.endsWith("/chat/completions")) return base;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + "/chat/completions";
    }

    private String braveKey() {
        return prefs.getString("brave_key", "").trim();
    }

    private boolean webOn() {
        return prefs.getBoolean("web", false) && !braveKey().isEmpty();
    }

    private int bodySp() {
        int f = prefs.getInt("font", 1);
        return FONT_SP[Math.max(0, Math.min(FONT_SP.length - 1, f))];
    }

    private static JSONObject newMsg(String role, String content, String img) {
        JSONObject o = new JSONObject();
        try {
            o.put("role", role);
            o.put("content", content);
            if (img != null && !img.isEmpty()) o.put("img", img);
        } catch (Exception ignored) {
        }
        return o;
    }

    private Button button(String label, int bg, int fg, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setBackground(rounded(bg, 10));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(listener);
        return b;
    }

    private Button smallButton(String label, View.OnClickListener listener) {
        Button b = button(label, SURFACE, TEXT, listener);
        b.setTextSize(12);
        return b;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, MUTED);
        t.setPadding(0, dp(10), 0, dp(2));
        return t;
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

    private CheckBox checkbox(String text, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setTextColor(TEXT);
        c.setChecked(checked);
        return c;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int vMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(0, vMargin, 0, vMargin);
        return p;
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

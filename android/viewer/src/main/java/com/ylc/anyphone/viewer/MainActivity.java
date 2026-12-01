package com.ylc.anyphone.viewer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * AnyPhone izleyici: ayni agdaki host telefona baglanir, H.264 akisini cozer,
 * dokunma/kaydirma/tus komutlarini geri gonderir. Arada bilgisayar yoktur.
 */
public class MainActivity extends Activity {

    private static final String TAG = "AnyPhoneViewer";
    private static final String PREFS = "viewer";
    private static final String NSD_TYPE = "_anyphone._tcp";

    private static final int BG = 0xFF0B0F14;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int MUTED = 0xFF8B9BAD;
    private static final int ACCENT = 0xFF2E7DF7;

    private FrameLayout root;
    private SurfaceView surface;
    private LinearLayout toolbar;
    private LinearLayout connectPanel;
    private LinearLayout foundList;
    private TextView statusView;
    private EditText ipInput;
    private EditText roomInput;
    private EditText pinInput;

    private OkHttpClient http;
    private WebSocket ws;
    private PlayerDecoder decoder;
    private final Handler main = new Handler(Looper.getMainLooper());

    private int videoW;
    private int videoH;

    private double lastLat;
    private double lastLng;
    private float lastAcc;

    private JSONArray historyPoints = new JSONArray();
    private JSONArray zones = new JSONArray();
    private int batteryLevel = -1;
    private boolean batteryCharging = false;
    private String bedStart = "";
    private String bedEnd = "";

    private NsdManager nsd;
    private NsdManager.DiscoveryListener discoveryListener;
    private boolean resolving;
    private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<>();

    // jest durumu
    private float downX, downY, lastX, lastY;
    private long downAt;
    private float travel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        http = new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .pingInterval(15, TimeUnit.SECONDS)
                .build();
        decoder = new PlayerDecoder(msg -> main.post(() -> status("decoder: " + msg)));
        setContentView(buildUi());
        startDiscovery();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    // ---- arayuz -------------------------------------------------------------

    private View buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surface = new SurfaceView(this);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sp.gravity = Gravity.CENTER;
        root.addView(surface, sp);
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) { decoder.setSurface(holder.getSurface()); }
            @Override public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) { }
            @Override public void surfaceDestroyed(SurfaceHolder holder) { decoder.setSurface(null); }
        });
        surface.setOnTouchListener(this::onTouch);

        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setBackgroundColor(0xFF131A22);
        toolbar.setPadding(dp(6), dp(6), dp(6), dp(6));
        toolbar.addView(button("◀", v -> sendKey("back"), 1));
        toolbar.addView(button("●", v -> sendKey("home"), 1));
        toolbar.addView(button("▣", v -> sendKey("recents"), 1));
        toolbar.addView(button("≡", v -> sendKey("notifications"), 1));
        toolbar.addView(button("⌨", v -> promptText(), 1));
        toolbar.addView(button("📍", v -> showLocation(), 1));
        toolbar.addView(button("⚙", v -> openMenu(), 1));
        toolbar.addView(button("⛓", v -> togglePanel(), 1));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.gravity = Gravity.BOTTOM;
        root.addView(toolbar, tp);

        connectPanel = new LinearLayout(this);
        connectPanel.setOrientation(LinearLayout.VERTICAL);
        connectPanel.setBackgroundColor(BG);
        connectPanel.setPadding(dp(20), dp(28), dp(20), dp(20));
        connectPanel.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("AnyPhone İzleyici");
        title.setTextColor(TEXT);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        connectPanel.addView(title, lp(0, 4, 0, 4));

        TextView sub = new TextView(this);
        sub.setText("Host telefondaki AnyPhone'u aç, aynı Wi-Fi'da ol. Aşağıda otomatik bulunur.");
        sub.setTextColor(MUTED);
        sub.setTextSize(13);
        connectPanel.addView(sub, lp(0, 4, 0, 12));

        foundList = new LinearLayout(this);
        foundList.setOrientation(LinearLayout.VERTICAL);
        connectPanel.addView(foundList, lp(0, 0, 0, 12));

        ipInput = field("Host IP (örn. 192.168.1.37:8787) — veya wss://relay-adresi", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        connectPanel.addView(ipInput, lp(0, 0, 0, 10));

        roomInput = field("Oda (relay modunda: home)", InputType.TYPE_CLASS_TEXT);
        roomInput.setText("home");
        connectPanel.addView(roomInput, lp(0, 0, 0, 10));

        pinInput = field("PIN", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        connectPanel.addView(pinInput, lp(0, 0, 0, 14));

        Button connect = button("Bağlan", v -> connect(), 0);
        connect.setBackgroundColor(ACCENT);
        connectPanel.addView(connect, lp(0, 0, 0, 12));

        statusView = new TextView(this);
        statusView.setText("hazır");
        statusView.setTextColor(MUTED);
        statusView.setTextSize(12);
        connectPanel.addView(statusView, lp(0, 0, 0, 10));

        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(connectPanel, cp);

        // son kullanilan IP/PIN
        SharedPreferences p = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        ipInput.setText(p.getString("ip", ""));
        roomInput.setText(p.getString("room", "home"));
        String savedPin = p.getString("pin", "");
        pinInput.setText(savedPin.isEmpty() ? "482913" : savedPin);
        return root;
    }

    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextColor(TEXT);
        e.setHintTextColor(0xFF5A6B7C);
        e.setSingleLine(true);
        e.setBackgroundColor(0xFF131A22);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    private Button button(String label, View.OnClickListener l, int weight) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setBackgroundColor(0xFF1A2430);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, weight == 0 ? 1 : weight);
        b.setLayoutParams(p);
        return b;
    }

    private void togglePanel() {
        runOnUiThread(() -> connectPanel.setVisibility(
                connectPanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
    }

    private void status(String text) {
        statusView.setText(text);
        Log.i(TAG, text);
    }

    /** Host'tan gelen uyari: sistem bildirimi + ekran uyarisi. */
    private void notifyAlert(String text) {
        status("⚠ " + text);
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel("alerts", "AnyPhone uyarilari",
                        NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "alerts")
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle("AnyPhone uyarisi")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true);
            nm.notify(1001, b.build());
        } catch (Exception e) {
            Log.w(TAG, "bildirim gosterilemedi: " + e.getMessage());
        }
    }

    // ---- baglanti -----------------------------------------------------------

    private void connect() {
        String host = ipInput.getText().toString().trim();
        String room = roomInput.getText().toString().trim();
        String pin = pinInput.getText().toString().trim();
        if (host.isEmpty()) {
            status("Host IP veya relay adresi gerekli");
            return;
        }

        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("ip", ipInput.getText().toString().trim())
                .putString("room", room)
                .putString("pin", pin).apply();

        closeSocket();

        String url;
        if (host.contains("://")) {
            // Relay modu: wss://sunucu/ws?room=..&role=viewer&pin=..
            String base = host;
            if (base.startsWith("http://")) base = "ws://" + base.substring("http://".length());
            else if (base.startsWith("https://")) base = "wss://" + base.substring("https://".length());
            else if (!base.startsWith("ws://") && !base.startsWith("wss://")) base = "wss://" + base;
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            if (!base.endsWith("/ws")) base = base + "/ws";
            url = base + "?room=" + Uri.encode(room.isEmpty() ? "home" : room)
                    + "&role=viewer&pin=" + Uri.encode(pin);
        } else {
            if (!host.contains(":")) host = host + ":8787";
            url = "ws://" + host + "/ws?role=viewer&pin=" + Uri.encode(pin);
        }

        status("bağlanıyor…");
        Request req = new Request.Builder().url(url).build();
        ws = http.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                main.post(() -> status("bağlandı, görüntü bekleniyor…"));
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                handleText(text);
            }

            @Override
            public void onMessage(WebSocket webSocket, ByteString bytes) {
                handleVideo(bytes.toByteArray());
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                main.post(() -> status("bağlantı hatası: " + t.getMessage()));
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                main.post(() -> status("bağlantı kapandı (" + code + ")"));
            }
        });
    }

    private void closeSocket() {
        if (ws != null) {
            try { ws.close(1000, "kapat"); } catch (Exception ignored) { }
            ws = null;
        }
    }

    private void handleText(String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type");
            if ("config".equals(type)) {
                int w = msg.optInt("width", 0);
                int h = msg.optInt("height", 0);
                byte[] avcC = android.util.Base64.decode(msg.optString("description", ""), android.util.Base64.NO_WRAP);
                videoW = w;
                videoH = h;
                decoder.configure(w, h, avcC);
                main.post(() -> {
                    layoutSurface(w, h);
                    connectPanel.setVisibility(View.GONE);
                    status("görüntü alınıyor " + w + "x" + h);
                });
            } else if ("notice".equals(type)) {
                main.post(() -> status(msg.optString("message")));
            } else if ("alert".equals(type)) {
                String alertText = msg.optString("message");
                main.post(() -> notifyAlert(alertText));
            } else if ("location".equals(type)) {
                lastLat = msg.optDouble("lat", 0);
                lastLng = msg.optDouble("lng", 0);
                lastAcc = (float) msg.optDouble("acc", 0);
                main.post(() -> status("📍 " + String.format("%.5f, %.5f", lastLat, lastLng)));
            } else if ("history".equals(type)) {
                JSONArray pts = msg.optJSONArray("points");
                if (pts != null) historyPoints = pts;
            } else if ("zones".equals(type)) {
                JSONArray z = msg.optJSONArray("zones");
                zones = z != null ? z : new JSONArray();
            } else if ("zone-event".equals(type)) {
                String name = msg.optString("name");
                boolean enter = "enter".equals(msg.optString("event"));
                main.post(() -> status("📍 " + name + (enter ? " → girildi" : " → ayrıldı")));
            } else if ("battery".equals(type)) {
                batteryLevel = msg.optInt("level", -1);
                batteryCharging = msg.optBoolean("charging", false);
            } else if ("bedtime".equals(type)) {
                bedStart = msg.optString("start", "");
                bedEnd = msg.optString("end", "");
            } else if ("bedtime-event".equals(type)) {
                main.post(() -> status("⏰ Yatma saatinde telefon kullanıldı"));
            } else if ("usage".equals(type)) {
                JSONArray apps = msg.optJSONArray("apps");
                boolean denied = msg.has("error");
                main.post(() -> showUsage(apps, denied));
            }
        } catch (Exception e) {
            Log.w(TAG, "metin: " + e.getMessage());
        }
    }

    private void handleVideo(byte[] frame) {
        if (frame.length < 10 || frame[0] != 1) return;
        long pts = 0;
        for (int i = 0; i < 8; i++) pts = (pts << 8) | (frame[1 + i] & 0xFF);
        boolean key = (frame[9] & 1) == 1;
        byte[] avcc = new byte[frame.length - 10];
        System.arraycopy(frame, 10, avcc, 0, avcc.length);
        decoder.feed(avcc, pts, key);
    }

    private void layoutSurface(int w, int h) {
        if (w <= 0 || h <= 0) return;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        float scale = Math.min((float) sw / w, (float) sh / h);
        int vw = Math.round(w * scale);
        int vh = Math.round(h * scale);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(vw, vh);
        p.gravity = Gravity.CENTER;
        surface.setLayoutParams(p);
        surface.getHolder().setFixedSize(w, h);
    }

    // ---- dokunma ------------------------------------------------------------

    private boolean onTouch(View v, android.view.MotionEvent ev) {
        float x = ev.getX();
        float y = ev.getY();
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = lastX = x;
                downY = lastY = y;
                downAt = System.currentTimeMillis();
                travel = 0;
                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                travel += Math.hypot(x - lastX, y - lastY);
                lastX = x;
                lastY = y;
                return true;
            case android.view.MotionEvent.ACTION_UP: {
                long dur = System.currentTimeMillis() - downAt;
                float vx = x * (float) videoW / Math.max(1, v.getWidth());
                float vy = y * (float) videoH / Math.max(1, v.getHeight());
                if (dur < 300 && travel < dp(8)) {
                    sendJson("{\"t\":\"tap\",\"x\":" + Math.round(vx) + ",\"y\":" + Math.round(vy) + "}");
                } else {
                    float sx = downX * (float) videoW / Math.max(1, v.getWidth());
                    float sy = downY * (float) videoH / Math.max(1, v.getHeight());
                    sendJson("{\"t\":\"swipe\",\"points\":[[" + Math.round(sx) + "," + Math.round(sy) + "],["
                            + Math.round(vx) + "," + Math.round(vy) + "]],\"ms\":" + Math.max(80, Math.min(dur, 6000)) + "}");
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void sendKey(String key) {
        sendJson("{\"t\":\"key\",\"key\":\"" + key + "\"}");
    }

    /** Host'un son bildirdigi konumu gosterir. */
    private void showLocation() {
        if (lastLat == 0 && lastLng == 0) {
            Toast.makeText(this, "Konum henüz gelmedi (host'ta konum izni gerekli)", Toast.LENGTH_LONG).show();
            return;
        }
        String coords = String.format("%.5f, %.5f", lastLat, lastLng);
        new AlertDialog.Builder(this)
                .setTitle("Host konumu")
                .setMessage(coords + "  (±" + Math.round(lastAcc) + " m)")
                .setPositiveButton("Haritada aç", (d, w) -> openMap(lastLat, lastLng))
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void openMap(double lat, double lng) {
        if (lat == 0 && lng == 0) {
            Toast.makeText(this, "Konum yok", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("geo:" + lat + "," + lng + "?q=" + lat + "," + lng)));
        } catch (Exception e) {
            Toast.makeText(this, "Harita uygulaması yok", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- ebeveyn araclari ---------------------------------------------------

    private void openMenu() {
        String[] items = {
                "Konum geçmişi (" + historyPoints.length() + " nokta)",
                "Bölgeler (" + zones.length() + ")",
                "Yatma saati",
                "Ekran süresi",
                "Pil durumu"
        };
        new AlertDialog.Builder(this)
                .setTitle("Ebeveyn araçları")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: showHistory(); break;
                        case 1: manageZones(); break;
                        case 2: editBedtime(); break;
                        case 3: requestUsage(); break;
                        default: showBattery(); break;
                    }
                })
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void showHistory() {
        if (historyPoints.length() == 0) {
            Toast.makeText(this, "Henüz konum kaydı yok", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, historyPoints.length() - 12);
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        for (int i = from; i < historyPoints.length(); i++) {
            try {
                JSONObject p = historyPoints.getJSONObject(i);
                sb.append(fmt.format(new Date(p.optLong("ts"))))
                        .append("  ")
                        .append(String.format("%.5f, %.5f (±%.0f m)",
                                p.optDouble("lat"), p.optDouble("lng"), p.optDouble("acc")))
                        .append('\n');
            } catch (Exception ignored) {
                // yoksay
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Konum geçmişi")
                .setMessage(sb.toString())
                .setPositiveButton("Haritada aç", (d, w) -> openMap(lastLat, lastLng))
                .setNeutralButton("Yenile", (d, w) -> sendJson("{\"t\":\"getHistory\"}"))
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void manageZones() {
        if (zones.length() == 0) {
            addZone();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < zones.length(); i++) {
            JSONObject z = zones.optJSONObject(i);
            if (z == null) continue;
            sb.append("• ").append(z.optString("name")).append("  (")
                    .append(Math.round(z.optDouble("r", 150))).append(" m)\n");
        }
        new AlertDialog.Builder(this)
                .setTitle("Bölgeler")
                .setMessage(sb.toString())
                .setPositiveButton("Yeni ekle", (d, w) -> addZone())
                .setNeutralButton("Tümünü sil", (d, w) -> {
                    zones = new JSONArray();
                    sendZones();
                })
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void addZone() {
        if (lastLat == 0 && lastLng == 0) {
            Toast.makeText(this, "Önce konum gelmeli (host'ta konum izni)", Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        EditText name = new EditText(this);
        name.setHint("Bölge adı (Ev, Okul…)");
        EditText radius = new EditText(this);
        radius.setHint("Yarıçap (metre)");
        radius.setText("150");
        radius.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(name);
        box.addView(radius);

        new AlertDialog.Builder(this)
                .setTitle("Yeni bölge")
                .setMessage(String.format("Merkez: %.5f, %.5f", lastLat, lastLng))
                .setView(box)
                .setPositiveButton("Kaydet", (d, w) -> {
                    try {
                        String zoneName = name.getText().toString().trim();
                        if (zoneName.isEmpty()) zoneName = "Bölge";
                        String rText = radius.getText().toString().trim();
                        int r = rText.isEmpty() ? 150 : Integer.parseInt(rText);
                        JSONObject z = new JSONObject();
                        z.put("name", zoneName);
                        z.put("lat", lastLat);
                        z.put("lng", lastLng);
                        z.put("r", r);
                        zones.put(z);
                        sendZones();
                    } catch (Exception e) {
                        Toast.makeText(this, "Kaydedilemedi", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void sendZones() {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "setZones");
            o.put("zones", zones.toString());
            sendJson(o.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    private void editBedtime() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        EditText start = new EditText(this);
        start.setHint("Başlangıç (22:00)");
        start.setText(bedStart);
        EditText end = new EditText(this);
        end.setHint("Bitiş (07:00)");
        end.setText(bedEnd);
        box.addView(start);
        box.addView(end);

        new AlertDialog.Builder(this)
                .setTitle("Yatma saati")
                .setMessage("Bu saat aralığında telefon açılırsa bildirim gelir.")
                .setView(box)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String s = start.getText().toString().trim();
                    String e = end.getText().toString().trim();
                    if (!s.matches("\\d{1,2}:\\d{2}") || !e.matches("\\d{1,2}:\\d{2}")) {
                        Toast.makeText(this, "Saat biçimi SS:dd olmalı", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        JSONObject o = new JSONObject();
                        o.put("t", "setBedtime");
                        o.put("start", s);
                        o.put("end", e);
                        sendJson(o.toString());
                        bedStart = s;
                        bedEnd = e;
                    } catch (Exception ignored) {
                        // yoksay
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void requestUsage() {
        sendJson("{\"t\":\"getUsage\"}");
        Toast.makeText(this, "Ekran süresi isteniyor…", Toast.LENGTH_SHORT).show();
    }

    private void showUsage(JSONArray apps, boolean denied) {
        if (denied) {
            new AlertDialog.Builder(this)
                    .setTitle("Ekran süresi")
                    .setMessage("Host telefonda kullanım erişimi izni verilmemiş.\n\n"
                            + "Ayarlar → Özel erişim → Kullanım erişimi → AnyPhone.")
                    .setPositiveButton("Tamam", null)
                    .show();
            return;
        }
        if (apps == null || apps.length() == 0) {
            Toast.makeText(this, "Bugün için kayıt yok", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < apps.length(); i++) {
            JSONObject a = apps.optJSONObject(i);
            if (a == null) continue;
            sb.append("• ").append(a.optString("label"))
                    .append("  ").append(a.optLong("ms") / 60000).append(" dk\n");
        }
        new AlertDialog.Builder(this)
                .setTitle("Ekran süresi (bugün)")
                .setMessage(sb.toString())
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void showBattery() {
        String text = batteryLevel < 0 ? "Bilgi gelmedi"
                : ("Pil: %" + batteryLevel + (batteryCharging ? " (şarjda)" : " (şarjda değil)"));
        new AlertDialog.Builder(this)
                .setTitle("Pil durumu")
                .setMessage(text)
                .setPositiveButton("Yenile", (d, w) -> sendJson("{\"t\":\"getState\"}"))
                .setNegativeButton("Kapat", null)
                .show();
    }

    private void promptText() {
        final EditText input = new EditText(this);
        input.setHint("Gönderilecek metin");
        new android.app.AlertDialog.Builder(this)
                .setTitle("Metin gönder")
                .setView(input)
                .setPositiveButton("Gönder", (d, w) -> {
                    String t = input.getText().toString();
                    try {
                        JSONObject o = new JSONObject();
                        o.put("t", "text");
                        o.put("text", t);
                        sendJson(o.toString());
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void sendJson(String json) {
        WebSocket w = ws;
        if (w == null) {
            Toast.makeText(this, "Bağlı değil", Toast.LENGTH_SHORT).show();
            return;
        }
        w.send(json);
    }

    // ---- kesif (mDNS) -------------------------------------------------------

    private void startDiscovery() {
        try {
            nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
            if (nsd == null) return;
            discoveryListener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String type) { }
                @Override public void onStartDiscoveryFailed(String type, int err) { }
                @Override public void onStopDiscoveryFailed(String type, int err) { }
                @Override public void onDiscoveryStopped(String type) { }
                @Override public void onServiceLost(NsdServiceInfo info) { }

                @Override
                public void onServiceFound(NsdServiceInfo info) {
                    if (!info.getServiceType().contains("anyphone")) return;
                    main.post(() -> enqueueResolve(info));
                }
            };
            nsd.discoverServices(NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Exception e) {
            Log.w(TAG, "kesif: " + e.getMessage());
        }
    }

    private void enqueueResolve(NsdServiceInfo info) {
        resolveQueue.add(info);
        resolveNext();
    }

    private void resolveNext() {
        if (resolving || resolveQueue.isEmpty() || nsd == null) return;
        NsdServiceInfo info = resolveQueue.poll();
        resolving = true;
        try {
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo i, int err) { resolving = false; resolveNext(); }

                @Override
                public void onServiceResolved(NsdServiceInfo i) {
                    resolving = false;
                    String host = i.getHost() != null ? i.getHost().getHostAddress() : null;
                    int port = i.getPort();
                    if (host != null) main.post(() -> addFound(host, port));
                    resolveNext();
                }
            });
        } catch (Exception e) {
            resolving = false;
        }
    }

    private void addFound(String host, int port) {
        String addr = host + ":" + port;
        for (int i = 0; i < foundList.getChildCount(); i++) {
            View v = foundList.getChildAt(i);
            if (v instanceof Button && addr.equals(v.getTag())) return;
        }
        Button b = new Button(this);
        b.setText("📱 " + addr + "  (bağlan)");
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setBackgroundColor(0xFF1A2430);
        b.setTag(addr);
        b.setOnClickListener(v -> {
            ipInput.setText(addr);
            connect();
        });
        foundList.addView(b);
    }

    @Override
    protected void onDestroy() {
        closeSocket();
        decoder.release();
        try {
            if (nsd != null && discoveryListener != null) nsd.stopServiceDiscovery(discoveryListener);
        } catch (Exception ignored) { }
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

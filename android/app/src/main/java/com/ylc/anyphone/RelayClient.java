package com.ylc.anyphone;

import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Relay sunucusuna WebSocket baglantisi.
 * Binary cerceve formati: [0]=1 | [1..8]=presentationTimeUs (BE) | [9]=flags(1=key) | [10..]=AVCC
 */
public final class RelayClient {

    private static final String TAG = "AnyPhone/Relay";
    private static final int TYPE_VIDEO = 1;

    public interface Listener {
        void onRelayOpen();

        void onRelayClosed(String reason);

        void onViewerJoined();

        void onViewerLeft();

        void onControl(JSONObject message);
    }

    private final Listener listener;
    private final OkHttpClient http;
    private volatile WebSocket socket;
    private volatile boolean closing;

    public RelayClient(Listener listener) {
        this.listener = listener;
        this.http = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .pingInterval(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public boolean isOpen() {
        return socket != null;
    }

    public void connect(String server, String room, String pin) {
        closing = false;
        String url = buildUrl(server, room, pin);
        Log.i(TAG, "baglaniyor: " + mask(url));
        Request request = new Request.Builder().url(url).build();
        socket = http.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                Log.i(TAG, "baglanti acildi");
                if (listener != null) listener.onRelayOpen();
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                handleText(text);
            }

            @Override
            public void onMessage(WebSocket webSocket, ByteString bytes) {
                // host tarafinda binary mesaj beklemiyoruz
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                socket = null;
                if (!closing && listener != null) listener.onRelayClosed(code + " " + reason);
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                socket = null;
                if (!closing && listener != null) {
                    listener.onRelayClosed(t.getClass().getSimpleName() + ": " + t.getMessage());
                }
            }
        });
    }

    private void handleText(String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type");
            if ("viewer-joined".equals(type)) {
                if (listener != null) listener.onViewerJoined();
                return;
            }
            if ("viewer-left".equals(type)) {
                if (listener != null) listener.onViewerLeft();
                return;
            }
            if ("hello".equals(type)) {
                return;
            }
            if (listener != null) listener.onControl(msg);
        } catch (Exception e) {
            Log.w(TAG, "metin mesaji okunamadi: " + e.getMessage());
        }
    }

    public void sendVideo(byte[] avcc, long ptsUs, boolean keyFrame) {
        WebSocket ws = socket;
        if (ws == null) return;
        byte[] frame = new byte[10 + avcc.length];
        frame[0] = (byte) TYPE_VIDEO;
        for (int i = 0; i < 8; i++) {
            frame[1 + i] = (byte) (ptsUs >>> (8 * (7 - i)));
        }
        frame[9] = (byte) (keyFrame ? 1 : 0);
        System.arraycopy(avcc, 0, frame, 10, avcc.length);
        try {
            ws.send(ByteString.of(frame));
        } catch (RuntimeException e) {
            Log.w(TAG, "video gonderilemedi: " + e.getMessage());
        }
    }

    public void sendConfig(byte[] avcC, String codec, int width, int height) {
        if (avcC == null) return;
        WebSocket ws = socket;
        if (ws == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "config");
            msg.put("codec", codec);
            msg.put("width", width);
            msg.put("height", height);
            msg.put("description", Base64.encodeToString(avcC, Base64.NO_WRAP));
            ws.send(msg.toString());
        } catch (Exception e) {
            Log.w(TAG, "config gonderilemedi: " + e.getMessage());
        }
    }

    public void sendNotice(String message) {
        WebSocket ws = socket;
        if (ws == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "notice");
            msg.put("message", message);
            ws.send(msg.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    /** Ham JSON metni (izleme mesajlari, uyarilar). */
    public void sendRaw(String json) {
        WebSocket ws = socket;
        if (ws == null) return;
        try {
            ws.send(json);
        } catch (Exception ignored) {
            // yoksay
        }
    }

    public void close() {
        closing = true;
        WebSocket ws = socket;
        socket = null;
        if (ws != null) {
            try { ws.close(1000, "kapatildi"); } catch (Exception ignored) { }
        }
    }

    private static String buildUrl(String server, String room, String pin) {
        String s = server == null ? "" : server.trim();
        if (s.isEmpty()) s = "ws://127.0.0.1:8787";
        if (s.startsWith("http://")) s = "ws://" + s.substring("http://".length());
        else if (s.startsWith("https://")) s = "wss://" + s.substring("https://".length());
        else if (!s.startsWith("ws://") && !s.startsWith("wss://")) s = "ws://" + s;

        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (!s.endsWith("/ws")) s = s + "/ws";

        String device = Uri.encode(Build.MANUFACTURER + " " + Build.MODEL);
        return s + "?room=" + Uri.encode(room) + "&role=host&pin=" + Uri.encode(pin)
                + "&device=" + device;
    }

    private static String mask(String url) {
        int i = url.indexOf("&pin=");
        return i < 0 ? url : url.substring(0, i) + "&pin=***";
    }
}

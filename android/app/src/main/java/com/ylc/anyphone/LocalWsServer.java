package com.ylc.anyphone;

import android.util.Log;

import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.util.Map;

/**
 * Telefonun kendi icinde calisan WebSocket sunucusu.
 * Izleyici uygulama dogrudan bu sunucuya baglanir; arada bilgisayar/relay yoktur.
 *
 * Protokol mevcut relay ile ayni:
 *   - binary: [0]=1 | [1..8]=ptsUs | [9]=flags(1=key) | [10..]=AVCC
 *   - text  : JSON kontrol mesajlari ({"t":"tap"...}) ve {"type":"config"...}
 */
public final class LocalWsServer extends org.java_websocket.server.WebSocketServer {

    private static final String TAG = "AnyPhone/LocalServer";

    public interface Listener {
        void onLocalViewerConnected();

        void onLocalViewerDisconnected();

        void onLocalControl(JSONObject msg);
    }

    private final String pin;
    private final Listener listener;
    private volatile org.java_websocket.WebSocket viewer;

    public LocalWsServer(int port, String pin, Listener listener) {
        super(new InetSocketAddress(port));
        this.pin = pin;
        this.listener = listener;
        setReuseAddr(true);
    }

    @Override
    public void onOpen(org.java_websocket.WebSocket conn,
                       org.java_websocket.handshake.ClientHandshake handshake) {
        String q = handshake.getResourceDescriptor();
        Map<String, String> params = parseQuery(q);
        String role = params.get("role");
        String got = params.get("pin");

        if (!"viewer".equals(role) || pin == null || !pin.equals(got)) {
            Log.w(TAG, "reddedildi: role=" + role);
            conn.close(4003, "pin");
            return;
        }
        viewer = conn;
        Log.i(TAG, "izleyici baglandi: " + conn.getRemoteSocketAddress());
        if (listener != null) listener.onLocalViewerConnected();
    }

    @Override
    public void onClose(org.java_websocket.WebSocket conn, int code, String reason, boolean remote) {
        if (conn == viewer) {
            viewer = null;
            Log.i(TAG, "izleyici ayrildi");
            if (listener != null) listener.onLocalViewerDisconnected();
        }
    }

    @Override
    public void onMessage(org.java_websocket.WebSocket conn, String message) {
        try {
            listener.onLocalControl(new JSONObject(message));
        } catch (Exception e) {
            Log.w(TAG, "mesaj okunamadi: " + e.getMessage());
        }
    }

    @Override
    public void onMessage(org.java_websocket.WebSocket conn, java.nio.ByteBuffer message) {
        // izleyiciden binary beklemiyoruz
    }

    @Override
    public void onError(org.java_websocket.WebSocket conn, Exception ex) {
        Log.w(TAG, "hata: " + ex.getMessage());
    }

    @Override
    public void onStart() {
        Log.i(TAG, "yerel sunucu hazir (port " + getPort() + ")");
    }

    public boolean hasViewer() {
        return viewer != null;
    }

    public void sendVideo(byte[] avcc, long ptsUs, boolean keyFrame) {
        org.java_websocket.WebSocket v = viewer;
        if (v == null) return;
        byte[] frame = new byte[10 + avcc.length];
        frame[0] = 1;
        for (int i = 0; i < 8; i++) frame[1 + i] = (byte) (ptsUs >>> (8 * (7 - i)));
        frame[9] = (byte) (keyFrame ? 1 : 0);
        System.arraycopy(avcc, 0, frame, 10, avcc.length);
        try {
            v.send(frame);
        } catch (Exception ignored) {
            // baglanti kopmus olabilir
        }
    }

    public void sendConfig(byte[] avcC, String codec, int width, int height) {
        org.java_websocket.WebSocket v = viewer;
        if (v == null || avcC == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "config");
            msg.put("codec", codec);
            msg.put("width", width);
            msg.put("height", height);
            msg.put("description", android.util.Base64.encodeToString(avcC, android.util.Base64.NO_WRAP));
            v.send(msg.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    public void sendNotice(String text) {
        sendJsonMessage("notice", text);
    }

    /** Ebeveyne uyari (izleyici uygulama bildirim olarak gosterir). */
    public void sendAlert(String text) {
        sendJsonMessage("alert", text);
    }

    /** Ham JSON metni gonderir (izleme mesajlari). */
    public void sendRaw(String json) {
        org.java_websocket.WebSocket v = viewer;
        if (v == null) return;
        try {
            v.send(json);
        } catch (Exception ignored) {
            // yoksay
        }
    }

    /** Konum guncellemesi. */
    public void sendLocation(double lat, double lng, float accuracy, long timeMs) {
        org.java_websocket.WebSocket v = viewer;
        if (v == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "location");
            msg.put("lat", lat);
            msg.put("lng", lng);
            msg.put("acc", accuracy);
            msg.put("ts", timeMs);
            v.send(msg.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    private void sendJsonMessage(String type, String text) {
        org.java_websocket.WebSocket v = viewer;
        if (v == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", type);
            msg.put("message", text);
            v.send(msg.toString());
        } catch (Exception ignored) {
            // yoksay
        }
    }

    public void stopServer() {
        try {
            stop(1000);
        } catch (Exception ignored) {
            // yoksay
        }
    }

    private static Map<String, String> parseQuery(String resource) {
        java.util.HashMap<String, String> out = new java.util.HashMap<>();
        int q = resource.indexOf('?');
        if (q < 0) return out;
        String[] parts = resource.substring(q + 1).split("&");
        for (String p : parts) {
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            try {
                out.put(android.net.Uri.decode(p.substring(0, eq)),
                        android.net.Uri.decode(p.substring(eq + 1)));
            } catch (Exception ignored) {
                // yoksay
            }
        }
        return out;
    }
}

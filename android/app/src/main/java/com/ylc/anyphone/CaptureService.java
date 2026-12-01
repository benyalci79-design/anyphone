package com.ylc.anyphone;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On plandaki servis: ekrani yakalar, H.264'e kodlar, relay sunucusuna gonderir
 * ve izleyiciden gelen kontrol komutlarini uygular.
 */
public final class CaptureService extends Service
        implements ScreenEncoder.Sink, RelayClient.Listener, LocalWsServer.Listener {

    private static final String TAG = "AnyPhone/Capture";
    private static final int LOCAL_PORT = 8787;

    public static final String ACTION_START = "com.ylc.anyphone.action.START";
    public static final String ACTION_STOP = "com.ylc.anyphone.action.STOP";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_RESULT_DATA = "resultData";

    private static volatile boolean running;

    /** Aktif yerel sunucu (uyari gondermek icin statik erisim). */
    private static volatile LocalWsServer CURRENT_SERVER;

    /** Aktif relay baglantisi (uzak izleyici icin). */
    private static volatile RelayClient CURRENT_RELAY;

    /** Bagli izleyiciye uyari gonderir; izleyici yoksa false doner. */
    public static boolean sendAlert(String message) {
        boolean sent = false;
        LocalWsServer s = CURRENT_SERVER;
        if (s != null && s.hasViewer()) {
            try {
                s.sendAlert(message);
                sent = true;
            } catch (Exception ignored) {
                // yoksay
            }
        }
        RelayClient r = CURRENT_RELAY;
        if (r != null) {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("type", "alert");
                o.put("message", message);
                r.sendRaw(o.toString());
                sent = true;
            } catch (Exception ignored) {
                // yoksay
            }
        }
        return sent;
    }

    /** Ekran izni penceresinin otomatik onaylanmasi icin kisa sureli pencere. */
    private static final java.util.concurrent.atomic.AtomicLong CONSENT_ARMED_UNTIL =
            new java.util.concurrent.atomic.AtomicLong(0);

    public static void armConsent(long ms) {
        CONSENT_ARMED_UNTIL.set(System.currentTimeMillis() + ms);
    }

    public static boolean isAwaitingConsent() {
        return System.currentTimeMillis() < CONSENT_ARMED_UNTIL.get();
    }

    public static void disarmConsent() {
        CONSENT_ARMED_UNTIL.set(0);
    }

    public static boolean isRunning() {
        return running;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ScreenEncoder encoder;
    private RelayClient relay;
    private LocalWsServer localServer;
    private NsdAdvertiser nsd;
    private LocationTracker locationTracker;
    private Monitor monitor;
    private boolean lastLocationEnabled;
    private PowerManager.WakeLock wakeLock;
    private boolean viewerOnline;
    private boolean warnedNoAccessibility;

    /** Son uretilen keyframe. Ekran durgunken yeni izleyici bos ekran gormesin diye saklanir. */
    private volatile byte[] lastKeyFrame;

    private final Runnable reconnectTask = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (relay == null) relay = new RelayClient(CaptureService.this);
            relay.connect(Prefs.server(CaptureService.this), Prefs.room(CaptureService.this),
                    Prefs.pin(CaptureService.this));
        }
    };

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            Log.i(TAG, "projeksiyon durduruldu (sistem)");
            main.post(CaptureService.this::shutdown);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Notifications.ensureChannel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(intent.getAction())) {
            shutdown();
            return START_NOT_STICKY;
        }

        ensureForeground();

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (data == null) {
            Log.w(TAG, "ekran izni verisi yok");
            stopSelf();
            return START_NOT_STICKY;
        }

        startCapture(resultCode, data);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void ensureForeground() {
        Notification n = Notifications.buildService(this, Prefs.room(this), false);
        if (Build.VERSION.SDK_INT >= 29) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (LocationTracker.hasPermission(this)) {
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
            startForeground(Notifications.ID_SERVICE, n, type);
        } else {
            startForeground(Notifications.ID_SERVICE, n);
        }
    }

    private void startCapture(int resultCode, Intent data) {
        if (running) {
            Log.i(TAG, "onceki oturum kapatiliyor");
            shutdownInternal();
        }
        shuttingDown.set(false);

        try {
            MediaProjectionManager mpm =
                    (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                fail("MediaProjection servisi yok");
                return;
            }
            projection = mpm.getMediaProjection(resultCode, data);
            if (projection == null) {
                fail("ekran izni alinamadi");
                return;
            }
            projection.registerCallback(projectionCallback, main);

            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            Display display = wm != null ? wm.getDefaultDisplay() : null;
            if (display != null) {
                display.getRealMetrics(dm);
            } else {
                dm.widthPixels = 1080;
                dm.heightPixels = 1920;
                dm.densityDpi = 320;
            }

            int sw = Math.max(2, dm.widthPixels);
            int sh = Math.max(2, dm.heightPixels);
            int longEdge = Math.max(sw, sh);
            float scale = Math.min(1f, Prefs.maxLongEdge(this) / (float) longEdge);
            int vw = even(Math.round(sw * scale));
            int vh = even(Math.round(sh * scale));

            ControlService.setSizes(vw, vh, sw, sh);
            Log.i(TAG, "ekran " + sw + "x" + sh + " -> video " + vw + "x" + vh);

            encoder = new ScreenEncoder(vw, vh, Prefs.bitrate(this), 30, this);
            Surface surface = encoder.start();
            virtualDisplay = projection.createVirtualDisplay(
                    "anyphone", vw, vh, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    surface, null, null);

            running = true;

            // Hedef cihazda guncellemeyi arka planda indir (kurulum kullaniciya sorulur).
            checkForUpdatesInBackground();

            // Telefonun kendi icindeki sunucu: izleyici uygulama dogrudan buna baglanir.
            startLocalServer();

            // Konum paylasimi (izin verilmisse)
            startLocationSharing();

            // Izleme motoru: gecmis, bolgeler, pil, yatma saati, kullanim
            startMonitoring();

            // PC'deki relay (istege bagli; sunucu adresi bossa baglanilmaz).
            String server = Prefs.server(this);
            if (server != null && !server.trim().isEmpty()) {
                relay = new RelayClient(this);
                CURRENT_RELAY = relay;
                relay.connect(server, Prefs.room(this), Prefs.pin(this));
            }

            if (Prefs.keepAwake(this)) acquireWakeLock();

            updateNotification();
            Log.i(TAG, "yakalama basladi");
        } catch (Exception e) {
            Log.e(TAG, "yakalama baslatilamadi", e);
            fail("yakalama baslatilamadi: " + e.getMessage());
        }
    }

    private void fail(String message) {
        Log.e(TAG, message);
        if (relay != null) relay.sendNotice(message);
        shutdown();
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null) return;
        @SuppressWarnings("deprecation")
        PowerManager.WakeLock lock = pm.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "anyphone:capture");
        lock.setReferenceCounted(false);
        lock.acquire();
        wakeLock = lock;
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            nm.notify(Notifications.ID_SERVICE,
                    Notifications.buildService(this, Prefs.room(this), viewerOnline));
        } catch (RuntimeException ignored) {
            // bildirim izni yoksa sorun degil
        }
    }

    /** Guncelleme varsa APK'yi arka planda indirir; kurulum kullaniciya sorulur. */
    private void checkForUpdatesInBackground() {
        try {
            Updater.check(remote -> {
                if (remote == null) return;
                if (remote.code <= Updater.installedVersionCode(this)) return;
                java.io.File apk = ApkProvider.apkFile(this);
                if (apk.exists() && apk.length() > 1024 * 1024) return;
                Log.i(TAG, "guncelleme bulundu: " + remote.name + " - arka planda indiriliyor");
                Updater.download(this, remote.apkUrl, new Updater.DownloadCallback() {
                    @Override public void onProgress(int percent) { }

                    @Override public void onDone(java.io.File file) {
                        Log.i(TAG, "guncelleme indirildi: " + file.length() + " bayt");
                    }

                    @Override public void onError(String message) {
                        Log.w(TAG, "guncelleme indirilemedi: " + message);
                    }
                });
            });
        } catch (Exception e) {
            Log.w(TAG, "guncelleme kontrolu: " + e.getMessage());
        }
    }

    /** Konum izni varsa periyodik konum paylasimini baslatir. */
    private void startLocationSharing() {
        if (!LocationTracker.hasPermission(this)) {
            Log.i(TAG, "konum izni yok, paylasim kapali");
            return;
        }
        locationTracker = new LocationTracker();
        boolean ok = locationTracker.start(this, (lat, lng, accuracy, timeMs) -> {
            LocalWsServer s = localServer;
            if (s != null && s.hasViewer()) {
                s.sendLocation(lat, lng, accuracy, timeMs);
            }
            Monitor m = monitor;
            if (m != null) m.onLocation(lat, lng, accuracy, timeMs);
        });
        Log.i(TAG, "konum paylasimi: " + ok);

        // Konum anahtari kapatilirsa haber ver (veri gelmez, ama durumu bilelim).
        lastLocationEnabled = isLocationEnabled();
        main.post(locationWatch);
    }

    private boolean isLocationEnabled() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return false;
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private final Runnable locationWatch = new Runnable() {
        @Override
        public void run() {
            if (!running || locationTracker == null) return;
            boolean enabled = isLocationEnabled();
            if (enabled != lastLocationEnabled) {
                lastLocationEnabled = enabled;
                String text = enabled
                        ? "Cihazda konum acildi, paylasim devam ediyor."
                        : "Cihazda konum KAPATILDI. Konum paylasimi durdu.";
                Alerts.notifyParent(CaptureService.this, "AnyPhone: " + text);
                LocalWsServer s = localServer;
                if (s != null) s.sendNotice(text);
                Log.w(TAG, text);
            }
            main.postDelayed(this, 30_000);
        }
    };

    private void stopLocationSharing() {
        main.removeCallbacks(locationWatch);
        if (locationTracker != null) {
            locationTracker.stop();
            locationTracker = null;
        }
    }

    /** Izleme motorunu baslatir: konum gecmisi, bolgeler, pil, yatma saati, kullanim. */
    private void startMonitoring() {
        monitor = new Monitor(this, new Monitor.Sink() {
            @Override
            public void send(String json) {
                LocalWsServer s = localServer;
                if (s != null) s.sendRaw(json);
                RelayClient r = relay;
                if (r != null) r.sendRaw(json);
            }

            @Override
            public void alert(String message) {
                Alerts.notifyParent(CaptureService.this, message);
            }
        });
        monitor.start();
        Log.i(TAG, "izleme motoru basladi");
    }

    private void startLocalServer() {
        try {
            localServer = new LocalWsServer(LOCAL_PORT, Prefs.pin(this), this);
            localServer.start();
            CURRENT_SERVER = localServer;
            nsd = new NsdAdvertiser();
            nsd.register(this, LOCAL_PORT);
            Log.i(TAG, "yerel sunucu baslatildi: port " + LOCAL_PORT);
        } catch (Exception e) {
            Log.e(TAG, "yerel sunucu baslatilamadi: " + e.getMessage());
            localServer = null;
        }
    }

    private void stopLocalServer() {
        CURRENT_SERVER = null;
        LocalWsServer s = localServer;
        localServer = null;
        if (s != null) s.stopServer();
        if (nsd != null) {
            nsd.unregister();
            nsd = null;
        }
    }

    // ---- LocalWsServer.Listener --------------------------------------------

    @Override
    public void onLocalViewerConnected() {
        main.post(() -> {
            Log.i(TAG, "yerel izleyici baglandi");
            viewerOnline = true;
            warnedNoAccessibility = false;
            sendConfigIfReady();
            sendCachedKeyFrame();
            if (encoder != null) encoder.requestKeyFrame();
            updateNotification();
            notifyIfNoAccessibility(localServer);
            // Baglanti kurulduysa bekleyen uyariyi ilet
            Alerts.flushPending(this);
            // Izleme durumunu (konum gecmisi, bolgeler, pil, yatma saati) gonder
            Monitor m = monitor;
            if (m != null) m.sendState();
        });
    }

    @Override
    public void onLocalViewerDisconnected() {
        main.post(() -> {
            viewerOnline = false;
            updateNotification();
        });
    }

    @Override
    public void onLocalControl(JSONObject msg) {
        main.post(() -> handleControl(msg));
    }

    private void sendConfigIfReady() {
        if (encoder == null) return;
        byte[] avcC = encoder.getAvcC();
        if (avcC == null) return;
        if (relay != null) {
            relay.sendConfig(avcC, encoder.getCodecString(), encoder.getWidth(), encoder.getHeight());
        }
        if (localServer != null) {
            localServer.sendConfig(avcC, encoder.getCodecString(), encoder.getWidth(), encoder.getHeight());
        }
    }

    private void sendCachedKeyFrame() {
        byte[] cached = lastKeyFrame;
        if (cached == null) return;
        long pts = System.nanoTime() / 1000L;
        if (relay != null) relay.sendVideo(cached, pts, true);
        if (localServer != null) localServer.sendVideo(cached, pts, true);
    }

    private void notifyIfNoAccessibility(LocalWsServer s) {
        if (ControlService.isReady()) return;
        if (s != null) s.sendNotice("Erisilebilirlik servisi kapali: goruntu gelir ama dokunma calismaz.");
    }

    // ---- ScreenEncoder.Sink -------------------------------------------------

    @Override
    public void onParameterSets(byte[] avcC, String codec, int width, int height) {
        sendConfigIfReady();
    }

    @Override
    public void onFrame(byte[] avcc, long ptsUs, boolean keyFrame) {
        if (keyFrame) lastKeyFrame = avcc;
        if (relay != null) relay.sendVideo(avcc, ptsUs, keyFrame);
        if (localServer != null) localServer.sendVideo(avcc, ptsUs, keyFrame);
    }

    @Override
    public void onEncoderError(String message) {
        Log.w(TAG, "encoder: " + message);
    }

    // ---- RelayClient.Listener ----------------------------------------------

    @Override
    public void onRelayOpen() {
        main.post(() -> {
            Log.i(TAG, "relay baglantisi kuruldu");
            sendConfigIfReady();
            main.removeCallbacks(reconnectTask);
        });
    }

    @Override
    public void onRelayClosed(String reason) {
        main.post(() -> {
            Log.w(TAG, "relay kapandi: " + reason);
            viewerOnline = false;
            updateNotification();
            if (!running || shuttingDown.get()) return;
            main.removeCallbacks(reconnectTask);
            main.postDelayed(reconnectTask, 3000);
        });
    }

    @Override
    public void onViewerJoined() {
        main.post(() -> {
            Log.i(TAG, "relay izleyicisi baglandi");
            viewerOnline = true;
            warnedNoAccessibility = false;
            sendConfigIfReady();
            sendCachedKeyFrame();
            if (encoder != null) encoder.requestKeyFrame();
            updateNotification();
            if (!ControlService.isReady() && relay != null) {
                relay.sendNotice("Erisilebilirlik servisi kapali: goruntu gelir ama dokunma calismaz.");
            }
            // Relay izleyicisi de durum bilgisini alsin
            Monitor m = monitor;
            if (m != null) m.sendState();
        });
    }

    @Override
    public void onViewerLeft() {
        main.post(() -> {
            viewerOnline = false;
            updateNotification();
        });
    }

    @Override
    public void onControl(JSONObject msg) {
        main.post(() -> handleControl(msg));
    }

    private void handleControl(JSONObject msg) {
        String type = msg.optString("t");
        ControlService control = ControlService.get();

        switch (type) {
            case "resume":
                if (encoder != null) encoder.requestKeyFrame();
                return;
            case "wake":
                wakeScreen();
                return;
            // ---- izleme istekleri (dokunma ile ilgisi yok) ----
            case "getState":
                if (monitor != null) monitor.sendState();
                return;
            case "getHistory":
                if (monitor != null) monitor.sendHistory();
                return;
            case "getUsage":
                if (monitor != null) monitor.sendUsage();
                return;
            case "setZones":
                if (monitor != null) monitor.setZones(msg.optString("zones", "[]"));
                return;
            case "setBedtime":
                if (monitor != null) monitor.setBedtime(msg.optString("start", ""), msg.optString("end", ""));
                return;
            default:
                break;
        }

        if (control == null) {
            if (!warnedNoAccessibility) {
                warnedNoAccessibility = true;
                String text = "Erisilebilirlik servisi kapali. Ayarlar > Erisilebilirlik > AnyPhone.";
                if (relay != null) relay.sendNotice(text);
                if (localServer != null) localServer.sendNotice(text);
            }
            return;
        }

        switch (type) {
            case "tap":
                control.tap((float) msg.optDouble("x", 0), (float) msg.optDouble("y", 0));
                break;
            case "swipe": {
                JSONArray arr = msg.optJSONArray("points");
                if (arr == null || arr.length() < 2) return;
                float[][] points = new float[arr.length()][2];
                for (int i = 0; i < arr.length(); i++) {
                    JSONArray p = arr.optJSONArray(i);
                    if (p == null) return;
                    points[i][0] = (float) p.optDouble(0, 0);
                    points[i][1] = (float) p.optDouble(1, 0);
                }
                control.swipe(points, msg.optLong("ms", 200));
                break;
            }
            case "key":
                control.globalAction(msg.optString("key"));
                break;
            case "text":
                control.setText(msg.optString("text", ""));
                break;
            default:
                Log.d(TAG, "bilinmeyen kontrol: " + type);
        }
    }

    private void wakeScreen() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null) return;
        @SuppressWarnings("deprecation")
        PowerManager.WakeLock lock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "anyphone:wake-pulse");
        lock.setReferenceCounted(false);
        lock.acquire(8000);
    }

    // ---- kapatma ------------------------------------------------------------

    private void shutdown() {
        shutdownInternal();
        stopForegroundCompat();
        stopSelf();
    }

    private void shutdownInternal() {
        if (!shuttingDown.compareAndSet(false, true)) return;
        running = false;
        viewerOnline = false;
        main.removeCallbacks(reconnectTask);

        RelayClient r = relay;
        relay = null;
        CURRENT_RELAY = null;
        if (r != null) r.close();

        stopLocalServer();
        stopLocationSharing();
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }

        ScreenEncoder e = encoder;
        encoder = null;
        if (e != null) e.stop();

        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Exception ignored) { }
            virtualDisplay = null;
        }
        if (projection != null) {
            MediaProjection p = projection;
            projection = null;
            try { p.unregisterCallback(projectionCallback); } catch (Exception ignored) { }
            try { p.stop(); } catch (Exception ignored) { }
        }
        if (wakeLock != null) {
            try { wakeLock.release(); } catch (Exception ignored) { }
            wakeLock = null;
        }
        Log.i(TAG, "oturum kapatildi");
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    private static int even(int v) {
        return Math.max(2, v - (v % 2));
    }
}

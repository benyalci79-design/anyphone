package com.ylc.anyphone;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Uzaktan gelen dokunma/kaydirma/metin olaylarini sisteme enjekte eder.
 * Kullanicinin Ayarlar > Erisilebilirlik yolundan elle etkinlestirmesi gerekir.
 */
public class ControlService extends AccessibilityService {

    private static final String TAG = "AnyPhone/Control";
    private static volatile ControlService instance;

    private static volatile boolean bootAutostartDone;

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    private static volatile float screenW = 1080f;
    private static volatile float screenH = 1920f;
    private static volatile float videoW = 1080f;
    private static volatile float videoH = 1920f;

    public static ControlService get() {
        return instance;
    }

    public static boolean isReady() {
        return instance != null;
    }

    /** Video (izleyicinin gordugu) boyut ile gercek ekran boyutu arasindaki eslemeyi ayarlar. */
    public static void setSizes(int vw, int vh, int sw, int sh) {
        videoW = Math.max(1, vw);
        videoH = Math.max(1, vh);
        screenW = Math.max(1, sw);
        screenH = Math.max(1, sh);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "erisilebilirlik servisi baglandi");
        // Servis, izin diyalogundan sonra baglanmissa diyalog acikta kalmis olabilir;
        // izin penceresi acik kaldigi surece periyodik olarak onay denemesi yap.
        armConsentRetries();
        scheduleBootAutostart();
    }

    private void armConsentRetries() {
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (CaptureService.isAwaitingConsent()) {
                    maybeAutoConfirmConsent();
                }
                handler.postDelayed(this, 400);
            }
        };
        handler.post(r);
    }

    /**
     * MIUI'de BOOT_COMPLETED geciktirilebiliyor; ama erisilebilirlik servisi acilista
     * sistem tarafindan baglanir. Bu yuzden yayin calismiyorsa ve cihaz yeni acilmisssa
     * ayar ekranini acip izin akisini baslatiyoruz.
     */
    private void scheduleBootAutostart() {
        if (CaptureService.isRunning()) return;
        if (!Prefs.autoStartOnBoot(this)) return;
        if (Prefs.pin(this).isEmpty()) return;
        // Sadece acilistan sonraki ilk 10 dakika icinde (elapsedRealtime acilista sifirlanir).
        if (android.os.SystemClock.elapsedRealtime() > 10 * 60 * 1000L) return;
        if (bootAutostartDone) return;
        bootAutostartDone = true;

        handler.postDelayed(() -> {
            if (CaptureService.isRunning()) return;
            // Zaten ekranda bir sey varsa kullaniciyi bolme.
            Log.i(TAG, "acilis otomatik baslatmasi deneniyor");
            android.content.Intent i = new android.content.Intent(this, AutoStartActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                startActivity(i);
            } catch (Exception e) {
                Log.w(TAG, "otomatik baslatma acilamadi: " + e.getMessage());
            }
        }, 1200);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Her olayda onay penceresini kontrol et: diyalog belirdigi an tiklanir.
        if (CaptureService.isAwaitingConsent()) {
            maybeAutoConfirmConsent();
        }
    }

    /**
     * Ekran izni diyalogunu (android:id/button1 = "Simdi baslat") otomatik onaylar.
     * Sadece SetupActivity izni yeni istediyse ve kisa bir sure icinde calisir.
     */
    private void maybeAutoConfirmConsent() {
        if (!CaptureService.isAwaitingConsent()) return;

        AccessibilityNodeInfo active = getRootInActiveWindow();
        java.util.List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
        Log.i(TAG, "onay taramasi: aktif=" + (active == null ? "yok" : active.getPackageName())
                + " pencere=" + windows.size());

        AccessibilityNodeInfo target = findConfirmButton(active);
        if (target == null) {
            // Diyalog ayri bir pencerede olabilir: tum pencereleri tara.
            for (android.view.accessibility.AccessibilityWindowInfo w : windows) {
                target = findConfirmButton(w.getRoot());
                if (target != null) break;
            }
        }
        Log.i(TAG, "onay dugmesi: " + (target == null ? "bulunamadi" : target.getText()));
        if (target != null) {
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Log.i(TAG, "ekran izni otomatik onaylandi: " + ok);
            CaptureService.disarmConsent();
        }
    }

    private AccessibilityNodeInfo findConfirmButton(AccessibilityNodeInfo root) {
        if (root == null) return null;

        java.util.List<AccessibilityNodeInfo> byId =
                root.findAccessibilityNodeInfosByViewId("android:id/button1");
        if (byId != null && !byId.isEmpty()) return byId.get(0);

        for (String label : new String[]{"başlat", "Başlat", "yayınla", "Yayınla"}) {
            java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                if (n.isClickable()) return n;
                AccessibilityNodeInfo parent = n.getParent();
                if (parent != null && parent.isClickable()) return parent;
            }
        }
        return null;
    }

    @Override
    public void onInterrupt() {
        // gerek yok
    }

    // ---- Dis API ------------------------------------------------------------

    public void tap(float vx, float vy) {
        if (Build.VERSION.SDK_INT < 24) return;
        float x = toScreenX(vx);
        float y = toScreenY(vy);
        Path path = new Path();
        path.moveTo(x, y);
        path.lineTo(x + 1f, y + 1f);
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build(), null, null);
    }

    public void swipe(float[][] points, long durationMs) {
        if (Build.VERSION.SDK_INT < 24 || points == null || points.length < 2) return;
        Path path = new Path();
        path.moveTo(toScreenX(points[0][0]), toScreenY(points[0][1]));
        for (int i = 1; i < points.length; i++) {
            path.lineTo(toScreenX(points[i][0]), toScreenY(points[i][1]));
        }
        long duration = Math.max(20, Math.min(durationMs, 6000));
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
                .build(), null, null);
    }

    public void globalAction(String key) {
        int action;
        switch (key) {
            case "back": action = GLOBAL_ACTION_BACK; break;
            case "home": action = GLOBAL_ACTION_HOME; break;
            case "recents": action = GLOBAL_ACTION_RECENTS; break;
            case "notifications": action = GLOBAL_ACTION_NOTIFICATIONS; break;
            default: return;
        }
        performGlobalAction(action);
    }

    /** Odakli metin alanina metin yazar (tamamen degistirir). */
    public void setText(String text) {
        AccessibilityNodeInfo focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        }
        if (focused == null) {
            Log.w(TAG, "odakli metin alani yok");
            return;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (!ok) Log.w(TAG, "metin yazilamadi (alan duzenlenebilir degil)");
        focused.recycle();
    }

    /** Ekrani uyandirir (kilit ekranini acmaz). */
    public void wakeScreen() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null) return;
        @SuppressWarnings("deprecation")
        PowerManager.WakeLock lock = pm.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "anyphone:wake");
        lock.acquire(10_000);
        // birak: ekran uyanik kalsin diye CaptureService kendi wakelock'unu tutuyor
        lock.release();
    }

    private static float toScreenX(float vx) {
        return vx * screenW / videoW;
    }

    private static float toScreenY(float vy) {
        return vy * screenH / videoH;
    }
}

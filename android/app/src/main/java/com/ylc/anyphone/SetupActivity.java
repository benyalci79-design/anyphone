package com.ylc.anyphone;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Ayar / izin ekrani. Uygulamanin baslatici simgesi yoktur; bu ekran
 *    adb shell am start -n com.ylc.anyphone/.SetupActivity
 * ile veya bildirime dokunularak acilir. Istersen LauncherAlias bileseni
 * etkinlestirilerek simge gorunur yapilabilir.
 */
public class SetupActivity extends Activity {

    public static final String EXTRA_AUTOSTART = "autostart";

    private static final int REQ_CAPTURE = 1001;
    private static final int REQ_NOTIFICATIONS = 1002;

    private static final int BG = 0xFF0B0F14;
    private static final int TEXT = 0xFFE6EDF3;
    private static final int MUTED = 0xFF8B9BAD;
    private static final int ACCENT = 0xFF2F81F7;

    private EditText serverInput;
    private EditText roomInput;
    private EditText pinInput;
    private CheckBox keepAwakeBox;
    private CheckBox hideIconBox;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        fillFromPrefs();
        // Bildirim izni bilerek istenmez: izin verilmeyince Android 13+ kalici
        // "ekran paylasimi" bildirimini gostermez (servis yine calisir).
        // Kullanici isterse "Bildirim ayarlarini ac" ile acabilir.

        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_AUTOSTART, false)) {
            statusView.setText("Acilista otomatik baslatiliyor…");
            statusView.postDelayed(this::startFlow, 1200);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    // ---- arayuz -------------------------------------------------------------

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(24), dp(20), dp(32));

        TextView title = new TextView(this);
        title.setText("AnyPhone Host");
        title.setTextColor(TEXT);
        title.setTextSize(26);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title, params(0, 0, 0, 4));

        TextView sub = new TextView(this);
        sub.setText("Bu cihazin ekrani baska bir telefondan gorulur ve kontrol edilir.");
        sub.setTextColor(MUTED);
        sub.setTextSize(13);
        root.addView(sub, params(0, 0, 0, 18));

        root.addView(label("Sunucu adresi"), params(0, 0, 0, 6));
        serverInput = field("ws://192.168.1.20:8787", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(serverInput, params(0, 0, 0, 14));

        root.addView(label("Oda"), params(0, 0, 0, 6));
        roomInput = field("home", InputType.TYPE_CLASS_TEXT);
        root.addView(roomInput, params(0, 0, 0, 14));

        root.addView(label("PIN"), params(0, 0, 0, 6));
        pinInput = field("sunucudaki PIN", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pinInput, params(0, 0, 0, 14));

        keepAwakeBox = new CheckBox(this);
        keepAwakeBox.setText("Ekrani acik tut (goruntu siyah olmasin)");
        keepAwakeBox.setTextColor(TEXT);
        keepAwakeBox.setTextSize(14);
        root.addView(keepAwakeBox, params(0, 0, 0, 18));

        hideIconBox = new CheckBox(this);
        hideIconBox.setText("Kurulum bitince simgeyi gizle");
        hideIconBox.setTextColor(TEXT);
        hideIconBox.setTextSize(14);
        hideIconBox.setChecked(Prefs.get(this).getBoolean("hideIconAfterSetup", true));
        root.addView(hideIconBox, params(0, 0, 0, 18));

        root.addView(button("Kaydet", false, v -> {
            savePrefs();
            toast("Kaydedildi");
            refreshStatus();
        }), params(0, 0, 0, 10));

        root.addView(button("Erisilebilirlik iznini ver", false, v -> openAccessibility()), params(0, 0, 0, 10));
        root.addView(button("Pil optimizasyonundan cikar", false, v -> requestBatteryExemption()), params(0, 0, 0, 10));
        root.addView(button("Bildirim ayarlarini ac (gizlemek icin)", false, v -> openNotificationSettings()), params(0, 0, 0, 10));
        root.addView(button("Otomatik baslatma izni (ekran ustu)", false, v -> openOverlaySettings()), params(0, 0, 0, 10));
        root.addView(button("Simgeyi gizle", false, v -> hideLauncherIcon()), params(0, 0, 0, 10));
        root.addView(button("Simgeyi geri getir", false, v -> showLauncherIcon()), params(0, 0, 0, 10));

        root.addView(button("Ekran iznini ver ve baslat", true, v -> startFlow()), params(0, 0, 0, 10));
        root.addView(button("Durdur", false, v -> stopCapture()), params(0, 0, 0, 22));

        statusView = new TextView(this);
        statusView.setTextColor(MUTED);
        statusView.setTextSize(12);
        statusView.setTypeface(Typeface.MONOSPACE);
        statusView.setTextIsSelectable(true);
        root.addView(statusView, params(0, 0, 0, 16));

        TextView note = new TextView(this);
        note.setTextColor(0xFF6E7F91);
        note.setTextSize(12);
        note.setText("Not: Yeniden baslatmadan sonra Android ekran iznini tekrar ister. "
                + "Bu yuzden telefonu kapatmadan, sarjda ve kilit acik birakmak en pratik kullanimdir. "
                + "Android 14+ her oturumda onay ister.");
        root.addView(note, params(0, 0, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(root);
        return scroll;
    }

    private TextView label(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(MUTED);
        tv.setTextSize(12);
        return tv;
    }

    private EditText field(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setTextColor(TEXT);
        et.setHintTextColor(0xFF5A6B7C);
        et.setTextSize(15);
        et.setSingleLine(true);
        et.setBackgroundColor(0xFF131A22);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    private Button button(String text, boolean primary, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? 0xFFFFFFFF : TEXT);
        b.setBackgroundColor(primary ? ACCENT : 0xFF1A2430);
        b.setOnClickListener(onClick);
        return b;
    }

    private LinearLayout.LayoutParams params(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---- durum --------------------------------------------------------------

    private void fillFromPrefs() {
        serverInput.setText(Prefs.server(this));
        roomInput.setText(Prefs.room(this));
        pinInput.setText(Prefs.pin(this));
        keepAwakeBox.setChecked(Prefs.keepAwake(this));
    }

    private void savePrefs() {
        Prefs.get(this).edit()
                .putString("server", serverInput.getText().toString().trim())
                .putString("room", roomInput.getText().toString().trim())
                .putString("pin", pinInput.getText().toString().trim())
                .putBoolean("keepAwake", keepAwakeBox.isChecked())
                .putBoolean("hideIconAfterSetup", hideIconBox.isChecked())
                .apply();
    }

    private void refreshStatus() {
        boolean accessibility = isAccessibilityEnabled();
        boolean capture = CaptureService.isRunning();
        String room = roomInput.getText().toString().trim();
        String pin = pinInput.getText().toString().trim();
        String http = httpBase(serverInput.getText().toString().trim());

        StringBuilder sb = new StringBuilder();
        sb.append("Erisilebilirlik : ").append(accessibility ? "ACIK" : "KAPALI").append('\n');
        sb.append("Ekran paylasimi  : ").append(capture ? "CALISIYOR" : "DURDU").append('\n');
        sb.append("Bildirimler     : ").append(notificationsEnabled() ? "ACIK" : "KAPALI (gizli)").append('\n');
        sb.append("Oto. baslatma   : ").append(overlayGranted() ? "ACIK" : "KAPALI").append('\n');
        sb.append("Sunucu          : ").append(serverInput.getText().toString().trim()).append('\n');
        sb.append("Oda / PIN       : ").append(room).append(" / ")
                .append(pin.isEmpty() ? "(bos!)" : "******").append('\n');
        sb.append('\n');
        sb.append("Izleyici adresi:\n").append(http).append("/?room=").append(room)
                .append("&pin=").append(pin);
        statusView.setText(sb.toString());
    }

    private static String httpBase(String ws) {
        String s = ws;
        if (s.startsWith("ws://")) s = "http://" + s.substring(5);
        else if (s.startsWith("wss://")) s = "https://" + s.substring(6);
        else if (!s.startsWith("http")) s = "http://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        ComponentName cn = new ComponentName(this, ControlService.class);
        if (enabled == null) return false;
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(cn.flattenToString())
                    || part.equalsIgnoreCase(cn.flattenToShortString())) {
                return true;
            }
        }
        return false;
    }

    // ---- aksiyonlar ---------------------------------------------------------

    private void openAccessibility() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            toast("AnyPhone > Erisilebilirlik servisini ac");
        } catch (Exception e) {
            toast("Erisilebilirlik ayarlari acilamadi");
        }
    }

    /** Bu uygulamanin bildirim ayarlarini acar; buradan bildirimler kapatilip tamamen gizlenebilir. */
    /** Gizlenmis simgeyi geri getirir (uygulama icinden). */
    private void showLauncherIcon() {
        try {
            ComponentName alias = new ComponentName(this, "com.ylc.anyphone.LauncherAlias");
            getPackageManager().setComponentEnabledSetting(alias,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
            Prefs.get(this).edit().putBoolean("iconHidden", false).apply();
            toast("Simge geri getirildi");
        } catch (Exception e) {
            toast("Yapilamadi: " + e.getMessage());
        }
    }

    private void openNotificationSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
                toast("Bildirim ayarlari acilamadi");
            }
        }
    }

    private boolean notificationsEnabled() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    private boolean overlayGranted() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    /** Acilista arka plandan ekran acabilmek icin "ekran ustunde goster" izni. */
    private void openOverlaySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            toast("AnyPhone icin izni ac");
        } catch (Exception e) {
            toast("Ekran ustu izin ekrani acilamadi");
        }
    }

    private void requestBatteryExemption() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                toast("Pil ayarlari acilamadi");
            }
        }
    }

    private void startFlow() {
        savePrefs();
        if (pinInput.getText().toString().trim().isEmpty()) {
            toast("PIN bos olamaz");
            return;
        }
        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            toast("Ekran yakalama desteklenmiyor");
            return;
        }
        // Erisilebilirlik servisi bu sure icinde onay penceresini otomatik tiklayabilir.
        // Servis bazen gec baglaniyor; pencere acik kaldigi surece deneme yapilabilsin.
        CaptureService.armConsent(120_000);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    private void stopCapture() {
        Intent i = new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_STOP);
        startService(i);
        toast("Durduruldu");
        refreshStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) return;
        CaptureService.disarmConsent();
        if (resultCode != RESULT_OK || data == null) {
            toast("Ekran izni verilmedi");
            return;
        }
        Intent svc = new Intent(this, CaptureService.class);
        svc.setAction(CaptureService.ACTION_START);
        svc.putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode);
        svc.putExtra(CaptureService.EXTRA_RESULT_DATA, data);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        if (hideIconBox != null && hideIconBox.isChecked()) {
            hideLauncherIcon();
        }
        finish();
    }

    /** Baslatici simgesini gizler; uygulama arka planda calismaya devam eder. */
    private void hideLauncherIcon() {
        try {
            ComponentName alias = new ComponentName(this, "com.ylc.anyphone.LauncherAlias");
            getPackageManager().setComponentEnabledSetting(alias,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
            Prefs.get(this).edit().putBoolean("iconHidden", true).apply();
            toast("Simge gizlendi. Geri getirmek icin adb: pm enable com.ylc.anyphone/.LauncherAlias");
        } catch (Exception e) {
            toast("Simge gizlenemedi: " + e.getMessage());
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
